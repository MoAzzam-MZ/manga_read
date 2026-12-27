package app.source;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Holds {@link SourceAdapter}s keyed by source type. Empty by default: remote
 * sources resolve cleanly ("no adapter" error) until an adapter is registered.
 */
@Component
public class AdapterRegistry {

    private final Map<String, SourceAdapter> adapters = new ConcurrentHashMap<>();

    public AdapterRegistry(List<SourceAdapter> adapters) {
        for (SourceAdapter adapter : adapters) {
            this.adapters.put(adapter.type(), adapter);
        }
    }

    public SourceAdapter get(String type) {
        return adapters.get(type);
    }

    public void register(String type, SourceAdapter adapter) {
        adapters.put(type, adapter);
    }
}
