package app.source;

import org.springframework.stereotype.Component;

/**
 * Exposes {@link MangaDexAdapter} as a ready source. A bean rather than a catalog
 * row: the index sync would deactivate any row it did not just see.
 */
@Component
public class MangaDexSource extends RemoteSource {

    public MangaDexSource(MangaDexAdapter adapter, SourceProperties props) {
        super("madox-mangadex", "mangadex", adapter, new CircuitBreaker(),
                props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (MangaDex AR)";
    }
}
