package com.example.TeamGen;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Nachtragen von Rolle/Seite aus dem Matchverlauf des League-Clients. Fehler behandelt {@link LcuExceptionHandler}. */
@RestController
@RequestMapping("/history-import")
public class HistoryImportController {

    private final HistoryImportService service;

    public HistoryImportController(HistoryImportService service) {
        this.service = service;
    }

    @GetMapping
    public List<HistoryImportService.ImportGame> preview() {
        return service.preview();
    }

    public record ImportRequest(List<Long> gameIds) {}

    @PostMapping
    public HistoryImportService.ImportResult importGames(@RequestBody ImportRequest request) {
        return service.importGames(request.gameIds() == null ? List.of() : request.gameIds());
    }
}
