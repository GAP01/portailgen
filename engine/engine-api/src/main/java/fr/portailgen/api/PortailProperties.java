package fr.portailgen.api;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Propriete {@code portail.metamodel} : chemin du fichier metamodel.json. */
@ConfigurationProperties("portail")
public class PortailProperties {

  private String metamodel;
  private String schema;

  /** Schéma PostgreSQL optionnel qualifiant les tables (sinon : schéma par défaut de la connexion). */
  public String getSchema() {
    return schema;
  }

  public void setSchema(String schema) {
    this.schema = schema;
  }

  public String getMetamodel() {
    return metamodel;
  }

  public void setMetamodel(String metamodel) {
    this.metamodel = metamodel;
  }
}
