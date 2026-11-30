package com.pdk.job.auth.service;

import com.pdk.job.auth.config.RegistrationEnabled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

@Service
@RegistrationEnabled
public class VerificationEmailDelivery {
    private static final Logger LOG = LoggerFactory.getLogger(VerificationEmailDelivery.class);
    private final VerificationEmailSender sender;
    private final Executor executor;
    private final boolean enabled;

    public VerificationEmailDelivery(VerificationEmailSender sender,
            @Qualifier("verificationEmailExecutor") Executor executor,
            @Value("${gjn.auth.otp-delivery-enabled:false}") boolean enabled) {
        this.sender = sender;
        this.executor = executor;
        this.enabled = enabled;
    }

    void afterCommit(String name, String address, VerificationChallengeService.Issued issued) {
        if (!enabled) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    executor.execute(() -> send(name, address, issued));
                } catch (RejectedExecutionException rejected) {
                    LOG.warn("Verification email queue is full or unavailable.");
                }
            }
        });
    }

    private void send(String name, String address, VerificationChallengeService.Issued issued) {
        try {
            sender.send(name, address, issued);
        } catch (Exception failure) {
            LOG.warn("Verification email delivery could not be confirmed.");
        }
    }
}
