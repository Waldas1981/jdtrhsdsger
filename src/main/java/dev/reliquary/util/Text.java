package dev.reliquary.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/** Tiny text helper so config strings can use '&' colour codes without touching every call site. */
public final class Text {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private Text() {
    }

    /** Parses '&' colour codes and strips the default italic that Minecraft adds to item lore. */
    public static Component of(String legacy) {
        if (legacy == null || legacy.isEmpty()) {
            return Component.empty();
        }
        return LEGACY.deserialize(legacy).decoration(TextDecoration.ITALIC, false);
    }
}
