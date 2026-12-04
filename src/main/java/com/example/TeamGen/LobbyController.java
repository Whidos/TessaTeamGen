package com.example.TeamGen;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Fehler des League-Clients behandelt {@link LcuExceptionHandler}. */
@RestController
public class LobbyController {

    private final LobbyService lobbyService;

    public LobbyController(LobbyService lobbyService) {
        this.lobbyService = lobbyService;
    }

    public record LobbyPlayers(List<String> players) {}

    @GetMapping("/lobby")
    public LobbyPlayers lobby() {
        return new LobbyPlayers(lobbyService.currentLobbyPlayers());
    }
}
