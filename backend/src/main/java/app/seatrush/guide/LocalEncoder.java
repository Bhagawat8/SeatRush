package app.seatrush.guide;

import dev.langchain4j.model.embedding.onnx.allminilml6v2q.AllMiniLmL6V2QuantizedEmbeddingModel;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class LocalEncoder {
    // Only public catalogue text is cached. Edits change the key immediately.
    private final Map<String, float[]> documents = new LinkedHashMap<>();
    private AllMiniLmL6V2QuantizedEmbeddingModel model;
    private boolean disabled;

    synchronized float[] document(String text) {
        var cached = documents.get(text);
        if (cached != null) return cached;
        var vector = encode(text);
        if (documents.size() >= 256) documents.remove(documents.keySet().iterator().next());
        documents.put(text, vector);
        return vector;
    }

    synchronized float[] encode(String text) {
        if (disabled || text.isBlank()) return new float[0];
        try {
            if (model == null) model = new AllMiniLmL6V2QuantizedEmbeddingModel(Runnable::run);
            return model.embed(text).content().vector();
        } catch (RuntimeException | LinkageError unavailable) {
            disabled = true;
            documents.clear();
            LoggerFactory.getLogger(LocalEncoder.class).warn("MiniLM unavailable ({}). Using catalogue filters.",
                unavailable.getClass().getSimpleName());
            return new float[0];
        }
    }

    static double cosine(float[] a, float[] b) {
        if (a.length != b.length || a.length == 0) return 0;
        double dot = 0, x = 0, y = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            x += a[i] * a[i];
            y += b[i] * b[i];
        }
        return x == 0 || y == 0 ? 0 : dot / Math.sqrt(x * y);
    }
}
