package app.source;

import org.springframework.stereotype.Component;

/** Exposes MadaraAdapter as the madoxmanga source madox-mangalek. */
@Component
public class MangaLekSource extends RemoteSource {

    public MangaLekSource(MadaraAdapter adapter, SourceProperties props) {
        super("madox-mangalek", "madara", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (مانجا ليك)";
    }
}
