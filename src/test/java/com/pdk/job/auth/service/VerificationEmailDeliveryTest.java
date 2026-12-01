package com.pdk.job.auth.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VerificationEmailDeliveryTest {
    private final VerificationEmailSender sender = mock(VerificationEmailSender.class);
    private final VerificationChallengeService.Issued issued = new VerificationChallengeService.Issued(
            UUID.randomUUID(), "000042", Duration.ofMinutes(5));
    private final TestTransactions transactions = new TestTransactions();
    private final TransactionTemplate template = new TransactionTemplate(transactions);

    @Test
    void dispatchesOnlyAfterCommit() throws Exception {
        var delivery = new VerificationEmailDelivery(sender, Runnable::run, true);
        doAnswer(invocation -> {
            assertTrue(transactions.committed);
            return null;
        }).when(sender).send("Candidate", "candidate@example.com", issued);
        template.executeWithoutResult(status -> {
            delivery.afterCommit("Candidate", "candidate@example.com", issued);
            verifyNoInteractions(sender);
        });
        verify(sender).send("Candidate", "candidate@example.com", issued);
    }

    @Test
    void dispatchesResetTemplateOnlyAfterCommit() throws Exception {
        var delivery = new VerificationEmailDelivery(sender, Runnable::run, true);
        doAnswer(invocation -> {
            assertTrue(transactions.committed);
            return null;
        }).when(sender).sendPasswordReset("Candidate", "candidate@example.com", issued);
        template.executeWithoutResult(status -> {
            delivery.afterCommit("Candidate", "candidate@example.com", issued,
                    VerificationChallengeService.Purpose.PASSWORD_RESET);
            verifyNoInteractions(sender);
        });
        verify(sender).sendPasswordReset("Candidate", "candidate@example.com", issued);
        verifyNoMoreInteractions(sender);
    }

    @Test
    void skipsDispatchOnRollbackAndWhenDeliveryIsDisabled() {
        var delivery = new VerificationEmailDelivery(sender, Runnable::run, true);
        assertThrows(IllegalStateException.class, () -> template.executeWithoutResult(status -> {
            delivery.afterCommit("Candidate", "candidate@example.com", issued);
            throw new IllegalStateException("simulated persistence failure");
        }));
        new VerificationEmailDelivery(sender, Runnable::run, false)
                .afterCommit("Candidate", "candidate@example.com", issued);
        verifyNoInteractions(sender);
    }

    @Test
    void providerFailureIsSwallowedWithoutRetry() throws Exception {
        var delivery = new VerificationEmailDelivery(sender, Runnable::run, true);
        String secretProviderPayload = "provider echoed OTP " + issued.code();
        doThrow(new IllegalStateException(secretProviderPayload)).when(sender)
                .send("Candidate", "candidate@example.com", issued);
        var logger = (Logger) LoggerFactory.getLogger(VerificationEmailDelivery.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            template.executeWithoutResult(status -> delivery.afterCommit("Candidate", "candidate@example.com", issued));
            verify(sender).send("Candidate", "candidate@example.com", issued);
            assertEquals(1, appender.list.size());
            assertFalse(appender.list.get(0).getFormattedMessage().contains(issued.code()));
            assertNull(appender.list.get(0).getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void queueRejectionDoesNotChangeCommitResult() {
        var delivery = new VerificationEmailDelivery(sender, command -> {
            throw new RejectedExecutionException();
        }, true);
        template.executeWithoutResult(status -> delivery.afterCommit("Candidate", "candidate@example.com", issued));
        assertTrue(transactions.committed);
        verifyNoInteractions(sender);
    }

    private static class TestTransactions extends AbstractPlatformTransactionManager {
        boolean committed;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            committed = false;
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            committed = true;
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            committed = false;
        }
    }
}
