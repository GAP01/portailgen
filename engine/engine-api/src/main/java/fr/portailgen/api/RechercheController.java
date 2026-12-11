package fr.portailgen.api;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/recherche")
public class RechercheController {

  static final String TOO_SHORT = "Saisissez au moins 2 caractères.";
  private static final int MAX_PER_TYPE = 20;

  private final PortailContextSource source;

  public RechercheController(PortailContextSource source) {
    this.source = source;
  }

  @GetMapping
  ResponseEntity<?> search(@RequestParam(name = "q", defaultValue = "") String q,
      @RequestParam(name = "parType", defaultValue = "5") int parType) {
    if (q.trim().length() < 2) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", TOO_SHORT));
    }
    return ResponseEntity.ok(source.current().search().search(q, Math.max(1, Math.min(parType, MAX_PER_TYPE))));
  }
}
