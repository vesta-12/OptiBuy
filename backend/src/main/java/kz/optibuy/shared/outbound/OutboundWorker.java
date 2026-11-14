package kz.optibuy.shared.outbound;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.annotation.Scheduled;

import kz.optibuy.shared.logging.LogContext;

/**
 * The background sender of this instance. Every {@code poll-interval} it claims as many due messages as it has idle
 * threads ({@code concurrency}, at most 32) and sends each on its own thread. Nothing waits in memory: a message is
 * claimed only when a thread is free for it, so a stuck provider fills the threads, not a queue.
 * <p>
 * Several instances share the queue through PostgreSQL alone ({@code FOR UPDATE SKIP LOCKED}, leases, tokens). On
 * shutdown it stops claiming, gives back what it claimed but had not started, and waits a few seconds for running
 * sends; a send cut short is taken over by another worker when its lease runs out.
 */
class OutboundWorker implements DisposableBean {

    static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(8);
    static final String JOB = "outbound-worker";
    private static final Logger log = LoggerFactory.getLogger(OutboundWorker.class);

    private final OutboundProcessor processor;
    private final OutboundProperties.Worker settings;
    private final Semaphore idle;
    private final ThreadPoolExecutor threads;
    private volatile boolean stopping;

    OutboundWorker(OutboundProcessor processor, OutboundProperties.Worker settings) {
        this.processor = processor;
        this.settings = settings;
        this.idle = new Semaphore(settings.concurrency());
        AtomicInteger number = new AtomicInteger();
        this.threads = new ThreadPoolExecutor(settings.concurrency(), settings.concurrency(), 0, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(settings.concurrency()), runnable -> {
                    Thread thread = new Thread(runnable, "outbound-" + number.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
    }

    /** Only this method takes permits, and it runs on one scheduler thread, so the permits it sees are its own. */
    @Scheduled(fixedDelayString = "${optibuy.outbound.worker.poll-interval}")
    void poll() {
        try (LogContext.Scope ignored = LogContext.job(JOB)) {
            pollOnce();
        }
    }

    private void pollOnce() {
        if (stopping) {
            return;
        }
        int free = idle.availablePermits();
        if (free == 0) {
            return;
        }
        List<ClaimedMessage> claimed;
        try {
            claimed = processor.claim(free);
        } catch (RuntimeException e) {
            log.warn("outbound worker could not claim messages: {}", e.getClass().getName());
            return;
        }
        for (ClaimedMessage message : claimed) {
            idle.acquireUninterruptibly();
            try {
                threads.execute(new Send(message));
            } catch (RejectedExecutionException e) {
                // shutdown began between the claim and here (audit F4): give the message back without an attempt
                idle.release();
                giveBack(message);
            }
        }
    }

    private void giveBack(ClaimedMessage message) {
        try {
            processor.release(message);
        } catch (RuntimeException failure) {
            log.warn("outbound message {}: not released ({}); its lease will run out", message.id(), failure.getClass().getName());
        }
    }

    /** One send; it keeps its message so that a send that never started can be given back (re-audit R7). */
    private final class Send implements Runnable {

        private final ClaimedMessage message;

        Send(ClaimedMessage message) {
            this.message = message;
        }

        @Override
        public void run() {
            try (LogContext.Scope ignored = LogContext.job(JOB)) {
                processor.deliver(message);
            } catch (RuntimeException e) {
                // the lease runs out and another attempt follows; the text may quote SQL with values, not logged
                log.warn("outbound message {}: the result was not recorded ({})", message.id(), e.getClass().getName());
            } finally {
                idle.release();
            }
        }
    }

    /**
     * Stops claiming and waits up to {@link #SHUTDOWN_WAIT} for running sends, less than the usual 10 seconds a
     * container gets before it is killed (audit F4). A send still running after that is taken over when its lease
     * runs out, so it may go out twice.
     */
    @Override
    public void destroy() throws InterruptedException {
        stopping = true;
        threads.shutdown();
        Duration wait = settings.lease().compareTo(SHUTDOWN_WAIT) < 0 ? settings.lease() : SHUTDOWN_WAIT;
        if (!threads.awaitTermination(wait.toMillis(), TimeUnit.MILLISECONDS)) {
            log.warn("outbound worker stopped with sends still running; their leases will run out");
            for (Runnable waiting : threads.shutdownNow()) {
                if (waiting instanceof Send send) {
                    giveBack(send.message);
                }
            }
        }
    }
}
