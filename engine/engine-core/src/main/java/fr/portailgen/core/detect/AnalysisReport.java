package fr.portailgen.core.detect;

import fr.portailgen.core.model.MetaModel;
import java.util.List;

public record AnalysisReport(MetaModel model, List<String> warnings) {
}
