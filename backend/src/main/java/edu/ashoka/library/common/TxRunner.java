package edu.ashoka.library.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * Runs a unit of work in one REPEATABLE READ transaction and retries deadlocks / lock timeouts
 * (SQLSTATE 40001 / 1213) up to 3 times with exponential back-off (A5 §5.3).
 */
@Component
public class TxRunner {
    private static final Logger log = LoggerFactory.getLogger(TxRunner.class);
    private static final int MAX_RETRIES = 3;
    private final TransactionTemplate tx;

    public TxRunner(PlatformTransactionManager tm) {
        this.tx = new TransactionTemplate(tm);
        this.tx.setIsolationLevel(TransactionTemplate.ISOLATION_REPEATABLE_READ);
    }

    public <T> T run(Supplier<T> work) {
        int attempt = 0;
        while (true) {
            try {
                return tx.execute(s -> work.get());
            } catch (PessimisticLockingFailureException ex) {
                attempt++;
                if (attempt > MAX_RETRIES) throw ex;
                long backoff = 50L * (1L << attempt) + (long) (Math.random() * 25);
                log.warn("Deadlock/lock timeout, retry {}/{} after {} ms", attempt, MAX_RETRIES, backoff);
                try { Thread.sleep(backoff); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw ex; }
            }
        }
    }

    public void runVoid(Runnable r) { run(() -> { r.run(); return null; }); }
}
