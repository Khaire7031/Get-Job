package com.pdk.job.service.EmailService;

import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.auth.http.HttpCredentialsAdapter;
import com.google.auth.oauth2.UserCredentials;
import com.google.api.services.gmail.Gmail;

public class AuthorizedGmailClient {
    public Gmail create(String clientId, String clientSecret, String refreshToken)
            throws Exception {
        UserCredentials credentials = UserCredentials.newBuilder()
                .setClientId(clientId).setClientSecret(clientSecret).setRefreshToken(refreshToken).build();
        credentials.refreshIfExpired();
        return new Gmail.Builder(GoogleNetHttpTransport.newTrustedTransport(), GsonFactory.getDefaultInstance(),
                request -> {
                    new HttpCredentialsAdapter(credentials).initialize(request);
                    request.setNumberOfRetries(0);
                    request.setLoggingEnabled(false);
                })
                .setApplicationName("Get Job Now")
                .build();
    }
}
