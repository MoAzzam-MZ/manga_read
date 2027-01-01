package app.source;

import org.springframework.stereotype.Component;

/** Exposes MangaBuddyAdapter as the madoxmanga source madox-mangabuddy. */
@Component
public class MangaBuddySource extends RemoteSource {

    public MangaBuddySource(MangaBuddyAdapter adapter, SourceProperties props) {
        super("madox-mangabuddy", "mangabuddy", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (MangaBuddy)";
    }
}
