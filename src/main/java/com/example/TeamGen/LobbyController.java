package com.example.TeamGen;

import com.example.TeamGen.LcuClient.LcuException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class LobbyController {

    private static final Logger log = LoggerFactory.getLogger(LobbyController.class);

    private final LobbyService lobbyService;

    public LobbyController(LobbyService lobbyService) {
        this.lobbyService = lobbyService;
    }

    public record LobbyPlayers(List<String> players) {}

    /** {@code error} ist ein fester Code fürs Programm, {@code message} ein Text für die Anzeige. */
    public record LobbyError(String error, String message) {}

    @GetMapping("/lobby")
    public LobbyPlayers lobby() {
        return new LobbyPlayers(lobbyService.currentLobbyPlayers());
    }

    @ExceptionHandler(LcuException.class)
    public ResponseEntity<LobbyError> handleLcuError(LcuException e) {
        HttpStatus status = switch (e.reason()) {
            case CLIENT_NOT_RUNNING -> HttpStatus.SERVICE_UNAVAILABLE;
            case NOT_IN_LOBBY -> HttpStatus.NOT_FOUND;
            case NOT_FOUND, UNEXPECTED -> HttpStatus.BAD_GATEWAY;
        };
        if (status == HttpStatus.BAD_GATEWAY) {
            log.warn("Lobby konnte nicht gelesen werden: {}", e.getMessage(), e);
        }
        return ResponseEntity.status(status).body(new LobbyError(e.reason().name(), e.getMessage()));
    }
}
