package kz.optibuy.shared.geo;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The geocoder of the tests: no network. By default it finds nothing (like {@link NoGeocoder}); a test sets an answer or a
 * failure and reads the queries. The context is shared by all tests, so a test that uses it calls {@link #reset()} first.
 */
public final class FakeGeocoder implements Geocoder {

    private final List<String> queries = new CopyOnWriteArrayList<>();
    private final List<Boolean> inTransaction = new CopyOnWriteArrayList<>();
    private volatile Optional<GeoPoint> answer = Optional.empty();
    private volatile RuntimeException failure;

    public void reset() {
        queries.clear();
        inTransaction.clear();
        answer = Optional.empty();
        failure = null;
    }

    public void answerWith(String lat, String lng) {
        answer = Optional.of(new GeoPoint(new java.math.BigDecimal(lat), new java.math.BigDecimal(lng)));
    }

    public void failWith(RuntimeException exception) {
        failure = exception;
    }

    public List<String> queries() {
        return List.copyOf(queries);
    }

    /** Whether any call came while a database transaction was active: it must never. */
    public boolean calledInsideTransaction() {
        return inTransaction.contains(true);
    }

    @Override
    public Optional<GeoPoint> locate(String addressLine, Duration timeout) {
        queries.add(addressLine);
        inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
        if (failure != null) {
            throw failure;
        }
        return answer;
    }
}
