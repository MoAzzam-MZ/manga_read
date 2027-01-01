package app.source;

import org.springframework.stereotype.Component;

/** Exposes WebtoonsAdapter as the madoxmanga source madox-webtoons. */
@Component
public class WebtoonsSource extends RemoteSource {

    public WebtoonsSource(WebtoonsAdapter adapter, SourceProperties props) {
        super("madox-webtoons", "webtoons", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (Webtoons)";
    }
}
