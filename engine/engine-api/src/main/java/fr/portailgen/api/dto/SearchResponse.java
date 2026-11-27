package fr.portailgen.api.dto;

import java.util.List;

/** direct : ligne à ouvrir immédiatement, ou null. */
public record SearchResponse(String q, List<SearchGroup> groups, LinkRef direct) {
}
