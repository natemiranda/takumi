package com.takumi.repo.jdbc;

import com.takumi.repo.Transactions;

import java.util.function.Supplier;

/** {@link Transactions} on top of {@link JdbcSession}: everything inside {@code run} commits or rolls back as one. */
public final class JdbcTransactions implements Transactions {

    private final JdbcSession session;

    public JdbcTransactions(JdbcSession session) {
        this.session = session;
    }

    @Override
    public <T> T run(Supplier<T> work) {
        return session.inTransaction(work);
    }
}
