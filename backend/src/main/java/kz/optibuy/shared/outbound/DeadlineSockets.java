package kz.optibuy.shared.outbound;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javax.net.SocketFactory;
import javax.net.ssl.SSLSocketFactory;

/**
 * A wall-clock limit for a whole SMTP conversation (audit finding F1). Socket timeouts limit each read, not the
 * conversation: a server that sends one byte just before every timeout, or a dozen slow round trips of STARTTLS and
 * AUTH, could keep a send going past its lease. Jakarta Mail creates its sockets through the factories here; while
 * {@link #within} runs, every socket the current thread opens is recorded, and when the limit passes a watchdog
 * closes them. A blocked read then fails at once, whatever the protocol (plain, STARTTLS, SMTPS).
 * <p>
 * Not covered: the DNS lookup of the server, which happens before any socket exists; it is bounded by the
 * resolver of the operating system.
 */
final class DeadlineSockets {

    private static final ThreadLocal<Conversation> CURRENT = new ThreadLocal<>();

    /** One for the JVM (re-audit R6): closing a socket is quick, and it never blocks on the sends it watches. */
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "outbound-smtp-deadline");
        thread.setDaemon(true);
        return thread;
    });

    private static final SocketFactory PLAIN = new Plain();

    SocketFactory plain() {
        return PLAIN;
    }

    /** @param configured the factory of {@code spring.mail.ssl.bundle}, or {@code null} for the JVM's default TLS */
    SSLSocketFactory tls(SSLSocketFactory configured) {
        return new Tls(configured != null ? configured : (SSLSocketFactory) SSLSocketFactory.getDefault());
    }

    /** The sockets of one send and whether its time is up. */
    private static final class Conversation {

        final List<Socket> sockets = new CopyOnWriteArrayList<>();
        volatile boolean expired;

        void expire() {
            expired = true;
            sockets.forEach(DeadlineSockets::closeQuietly);
        }
    }

    record Outcome<T>(T result, boolean expired) {
    }

    <T> Outcome<T> within(Duration limit, Supplier<T> action) {
        Conversation conversation = new Conversation();
        CURRENT.set(conversation);
        ScheduledFuture<?> alarm = WATCHDOG.schedule(conversation::expire, limit.toMillis(), TimeUnit.MILLISECONDS);
        try {
            T result = action.get();
            return new Outcome<>(result, conversation.expired);
        } finally {
            alarm.cancel(false);
            CURRENT.remove();
        }
    }

    private static <S extends Socket> S record(S socket) {
        Conversation conversation = CURRENT.get();
        if (conversation != null) {
            conversation.sockets.add(socket);
            if (conversation.expired) {
                closeQuietly(socket);
            }
        }
        return socket;
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // closing is all we want; the blocked read reports the failure
        }
    }

    private static final class Plain extends SocketFactory {

        @Override
        public Socket createSocket() {
            return record(new Socket());
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return record(new Socket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return record(new Socket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return record(new Socket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return record(new Socket(address, port, localAddress, localPort));
        }
    }

    /** The configured or default TLS (trust store; host name checks stay with Jakarta Mail), every socket recorded. */
    private static final class Tls extends SSLSocketFactory {

        private final SSLSocketFactory delegate;

        Tls(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket() throws IOException {
            return record(delegate.createSocket());
        }

        @Override
        public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException {
            return record(delegate.createSocket(socket, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return record(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return record(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return record(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return record(delegate.createSocket(address, port, localAddress, localPort));
        }
    }
}
