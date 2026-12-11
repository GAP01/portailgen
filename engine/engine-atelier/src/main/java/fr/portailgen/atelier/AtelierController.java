package fr.portailgen.atelier;

import fr.portailgen.atelier.AtelierService.AnalysisSummary;
import fr.portailgen.atelier.AtelierService.ColumnView;
import fr.portailgen.atelier.AtelierService.ImportPreview;
import fr.portailgen.atelier.AtelierService.ProjectInfo;
import fr.portailgen.atelier.AtelierService.ValueCount;
import fr.portailgen.core.overrides.Correction;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API de l'atelier : projet, analyse, corrections unitaires, import CSV de libellés, colonnes et valeurs. Les écritures
 * exigent un type de contenu ({@code application/json}, {@code text/csv}) qu'un formulaire d'un autre site ne peut pas
 * envoyer sans requête préalable CORS (refusée) ; voir aussi {@link LocalOriginFilter}.
 */
@RestController
@RequestMapping("/atelier/api")
public class AtelierController {

  public record AnalyseRequest(AtelierSource source, String password) {
  }

  public record SeedRequest(Integer rows, Long seed, Boolean force) {
  }

  public record Warnings(List<String> warnings) {
  }

  private final AtelierService service;

  public AtelierController(AtelierService service) {
    this.service = service;
  }

  @GetMapping("/projet")
  public ProjectInfo projet() {
    return service.project();
  }

  @PostMapping(path = "/analyse", consumes = MediaType.APPLICATION_JSON_VALUE)
  public AnalysisSummary analyse(@RequestBody AnalyseRequest req) {
    return service.analyse(req.source(), req.password());
  }

  @PutMapping(path = "/corrections", consumes = MediaType.APPLICATION_JSON_VALUE)
  public Warnings correction(@RequestBody Correction c) {
    return new Warnings(service.apply(c));
  }

  @PostMapping(path = "/import/apercu", consumes = "text/csv")
  public ImportPreview apercu(@RequestBody String csv) {
    return service.previewCsv(csv);
  }

  @PostMapping(path = "/import", consumes = "text/csv")
  public Warnings importer(@RequestBody String csv) {
    return new Warnings(service.applyCsv(csv));
  }

  @GetMapping("/tables/{table}")
  public List<ColumnView> table(@PathVariable String table) {
    return service.columns(table).columns();
  }

  @GetMapping("/tables/{table}/colonnes/{column}/valeurs")
  public List<ValueCount> valeurs(@PathVariable String table, @PathVariable String column) {
    return service.distinctValues(table, column);
  }

  /** Corps JSON obligatoire ({@code {}} pour les valeurs par défaut) : pas de génération sur une requête nue. */
  @PostMapping(path = "/seed", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<SeedJob.Status> seed(@RequestBody SeedRequest r) {
    return ResponseEntity.accepted().body(service.startSeed(r.rows(), r.seed(), Boolean.TRUE.equals(r.force())));
  }

  @GetMapping("/seed")
  public SeedJob.Status seedEtat() {
    return service.seedStatus();
  }

  /** Corps illisible (JSON mal formé, {@code type} de correction inconnu) : 400 en français, sans trace. */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<Map<String, String>> illisible(HttpMessageNotReadableException e, HttpServletRequest req) {
    String what = req.getRequestURI().endsWith("/corrections") ? "Correction illisible" : "Requête illisible";
    Throwable cause = e.getMostSpecificCause();
    String detail = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage().lines()
        .findFirst().orElse("");
    return ResponseEntity.badRequest().body(Map.of("message", what + " : " + detail));
  }

  @ExceptionHandler(AtelierService.Refus.class)
  ResponseEntity<Map<String, String>> refus(AtelierService.Refus e) {
    return ResponseEntity.status(e.status()).body(Map.of("message", e.getMessage()));
  }
}
