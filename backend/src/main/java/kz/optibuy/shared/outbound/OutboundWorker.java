package kz.optibuy.shared.outbound;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * The background sender of this instance. Every {@code poll-interval} it claims as many due messages as it has idle
 * threads ({@code concurrency}, at most 32) and sends each on its own thread. Nothing waits in memory: a message is
 * claimed only when a thread is free for it, so a stuck provider fills the threads, not a queue.
 * <p>
 * Several instances share the queue through PostgreSQL alone ({@code FOR UPDATE SKIP LOCKED}, leases, tokens). On
 * shutdown it stops claiming and gives running sends the length of a lease to finish; a send cut short is taken
 * over by another worker when its lease runs out.
 */
class OutboundWorker implements DisposableBean {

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
            threads.execute(() -> {
                try {
                    processor.deliver(message);
                } catch (RuntimeException e) {
                    // the lease runs out and another attempt follows; the text may quote SQL with values, not logged
                    log.warn("outbound message {}: the result was not recorded ({})", message.id(), e.getClass().getName());
                } finally {
                    idle.release();
                }
            });
        }
    }

    @Override
    public void destroy() throws InterruptedException {
        stopping = true;
        threads.shutdown();
        if (!threads.awaitTermination(settings.lease().toMillis(), TimeUnit.MILLISECONDS)) {
            log.warn("outbound worker stopped with sends still running; their leases will run out");
            threads.shutdownNow();
        }
    }
}
