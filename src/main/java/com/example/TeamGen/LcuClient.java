package com.example.TeamGen;

import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.Socket;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.time.Duration;

/**
 * HTTP-Zugriff auf die lokale League-Client-API.
 * <p>
 * Der Client nutzt ein selbstsigniertes Zertifikat. Die Zertifikatsprüfung ist deshalb nur für
 * diesen HTTP-Client abgeschaltet (nicht für den Rest der Anwendung), und er verbindet sich
 * ausschließlich mit 127.0.0.1 auf dem Port aus dem Lockfile.
 */
@Component
public class LcuClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private final LcuLocator locator;
    private final JdkClientHttpRequestFactory requestFactory;

    public LcuClient(LcuLocator locator) {
        this.locator = locator;
        HttpClient http = HttpClient.newBuilder()
                .sslContext(loopbackSslContext())
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        this.requestFactory = new JdkClientHttpRequestFactory(http);
        this.requestFactory.setReadTimeout(READ_TIMEOUT);
    }

    /** GET auf einen LCU-Endpunkt, z. B. {@code get(Lobby.class, "/lol-lobby/v2/lobby")}. */
    public <T> T get(Class<T> type, String path, Object... uriVariables) {
        // Bei jedem Aufruf neu lesen: Port und Passwort ändern sich mit jedem Client-Start
        LcuLocator.Credentials credentials = locator.find();
        RestClient client = RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl("https://127.0.0.1:" + credentials.port())
                .defaultHeaders(h -> h.setBasicAuth("riot", credentials.password()))
                .build();
        try {
            return client.get().uri(path, uriVariables).retrieve().body(type);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new LcuException(LcuException.Reason.NOT_FOUND, "Nicht gefunden: " + path, e);
            }
            throw new LcuException(LcuException.Reason.UNEXPECTED,
                    "League-Client antwortet mit HTTP " + e.getStatusCode().value() + ".", e);
        } catch (ResourceAccessException e) {
            // Verbindung abgelehnt oder Zeitüberschreitung: meist ein veraltetes Lockfile nach einem Absturz
            throw new LcuException(LcuException.Reason.CLIENT_NOT_RUNNING,
                    "League-Client ist nicht erreichbar. Läuft er noch?", e);
        } catch (RestClientException e) {
            throw new LcuException(LcuException.Reason.UNEXPECTED,
                    "Unerwartete Antwort vom League-Client.", e);
        }
    }

    private static SSLContext loopbackSslContext() {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{new AcceptAllTrustManager()}, null);
            return context;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SSL-Kontext für den League-Client konnte nicht erstellt werden.", e);
        }
    }

    /**
     * Akzeptiert jedes Zertifikat und prüft keinen Hostnamen. Wird nur für Verbindungen zu 127.0.0.1 benutzt.
     * Als {@link X509ExtendedTrustManager}, damit Java keine zusätzliche Hostnamen-Prüfung davorschaltet.
     */
    private static final class AcceptAllTrustManager extends X509ExtendedTrustManager {
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {}
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {}
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {}
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {}
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }

    /** Fehler beim Zugriff auf den League-Client. Die Nachricht ist für die Anzeige im Frontend gedacht. */
    public static class LcuException extends RuntimeException {

        public enum Reason { CLIENT_NOT_RUNNING, NOT_IN_LOBBY, NOT_FOUND, UNEXPECTED }

        private final Reason reason;

        public LcuException(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        public LcuException(Reason reason, String message, Throwable cause) {
            super(message, cause);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }
}
