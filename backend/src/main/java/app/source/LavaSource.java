package app.source;

import org.springframework.stereotype.Component;

/** Exposes ThemesiaAdapter as the madoxmanga source madox-lava. */
@Component
public class LavaSource extends RemoteSource {

    public LavaSource(ThemesiaAdapter adapter, SourceProperties props) {
        super("madox-lava", "themesia", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (لافا سكانز)";
    }
}
