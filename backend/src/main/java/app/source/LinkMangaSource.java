package app.source;

import org.springframework.stereotype.Component;

/** Exposes MadaraAdapter as the madoxmanga source madox-linkmanga. */
@Component
public class LinkMangaSource extends RemoteSource {

    public LinkMangaSource(MadaraAdapter adapter, SourceProperties props) {
        super("madox-linkmanga", "madara", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (مانجا لينك)";
    }
}
