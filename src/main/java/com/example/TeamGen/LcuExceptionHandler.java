package com.example.TeamGen;

import com.example.TeamGen.LcuClient.LcuException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Fehler beim Zugriff auf den League-Client (Lobby-Import, Matchverlauf) als JSON fürs Frontend. */
@RestControllerAdvice
public class LcuExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(LcuExceptionHandler.class);

    /** {@code error} ist ein fester Code fürs Programm, {@code message} ein Text für die Anzeige. */
    public record LcuError(String error, String message) {}

    @ExceptionHandler(LcuException.class)
    public ResponseEntity<LcuError> handleLcuError(LcuException e) {
        HttpStatus status = switch (e.reason()) {
            case CLIENT_NOT_RUNNING -> HttpStatus.SERVICE_UNAVAILABLE;
            case NOT_IN_LOBBY -> HttpStatus.NOT_FOUND;
            case NOT_FOUND, UNEXPECTED -> HttpStatus.BAD_GATEWAY;
        };
        if (status == HttpStatus.BAD_GATEWAY) {
            log.warn("Zugriff auf den League-Client fehlgeschlagen: {}", e.getMessage(), e);
        }
        return ResponseEntity.status(status).body(new LcuError(e.reason().name(), e.getMessage()));
    }
}
