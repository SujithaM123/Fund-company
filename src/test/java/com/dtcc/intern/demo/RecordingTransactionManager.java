package com.dtcc.intern.demo;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** Test transaction manager that only counts begins, commits and rollbacks, so unit tests can assert transaction outcomes. */
public class RecordingTransactionManager implements PlatformTransactionManager {

    public int begun;
    public int committed;
    public int rolledBack;

    public TransactionTemplate template() {
        return new TransactionTemplate(this);
    }

    @Override
    public TransactionStatus getTransaction(TransactionDefinition definition) throws TransactionException {
        begun++;
        return new SimpleTransactionStatus();
    }

    @Override
    public void commit(TransactionStatus status) throws TransactionException {
        committed++;
    }

    @Override
    public void rollback(TransactionStatus status) throws TransactionException {
        rolledBack++;
    }
}
