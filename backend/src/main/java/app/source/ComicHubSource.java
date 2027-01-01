package app.source;

import org.springframework.stereotype.Component;

/** Exposes ComicHubAdapter as the madoxmanga source madox-comichub. */
@Component
public class ComicHubSource extends RemoteSource {

    public ComicHubSource(ComicHubAdapter adapter, SourceProperties props) {
        super("madox-comichub", "comichub", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (ComicHubFree)";
    }
}
