package fr.portailgen.api;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Propriete {@code portail.metamodel} : chemin du fichier metamodel.json. */
@ConfigurationProperties("portail")
public class PortailProperties {

  private String metamodel;

  public String getMetamodel() {
    return metamodel;
  }

  public void setMetamodel(String metamodel) {
    this.metamodel = metamodel;
  }
}
