package app.source;

import org.springframework.stereotype.Component;

/** Exposes MangaFireAdapter as the madoxmanga source madox-mangafire. */
@Component
public class MangaFireSource extends RemoteSource {

    public MangaFireSource(MangaFireAdapter adapter, SourceProperties props) {
        super("madox-mangafire", "mangafire", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (MangaFire)";
    }
}
