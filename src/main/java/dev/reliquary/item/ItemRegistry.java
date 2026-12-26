package dev.reliquary.item;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Registry of every custom item the plugin knows about. */
public final class ItemRegistry {

    private final Map<String, ReliquaryItem> items = new LinkedHashMap<>();

    public void register(ReliquaryItem item) {
        items.put(item.id().toLowerCase(Locale.ROOT), item);
    }

    public ReliquaryItem get(String id) {
        return id == null ? null : items.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<ReliquaryItem> all() {
        return items.values();
    }

    public List<String> ids() {
        return new ArrayList<>(items.keySet());
    }
}
