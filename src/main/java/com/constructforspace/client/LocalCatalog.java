package com.constructforspace.client;

import net.minecraft.client.Minecraft;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;

final class LocalCatalog {
    final LinkedHashSet<String> favorites = new LinkedHashSet<>();
    final List<String> history = new ArrayList<>();
    private final Path file = Minecraft.getInstance().gameDirectory.toPath().resolve("config/constructforspace-catalog.properties");
    LocalCatalog() {
        if (!Files.isRegularFile(file)) return;
        try (var in = Files.newInputStream(file)) {
            var p = new Properties(); p.load(in);
            read(p.getProperty("favorites", ""), favorites, 512);
            read(p.getProperty("history", ""), history, 128);
        } catch (Exception ignored) { /* A damaged local file must not prevent opening the menu. */ }
    }
    private static void read(String data, java.util.Collection<String> target, int cap) {
        for (String id : data.split(",")) {
            if (target.size() >= cap) break;
            if (!id.isBlank() && net.minecraft.resources.ResourceLocation.tryParse(id) != null && !target.contains(id)) target.add(id);
        }
    }
    void toggle(String id) { if (!favorites.remove(id) && favorites.size() < 512) favorites.add(id); save(); }
    void remember(String id) {
        history.remove(id); history.add(0, id);
        while (history.size() > 128) history.remove(history.size()-1);
        save();
    }
    private void save() {
        try {
            Files.createDirectories(file.getParent());
            var p = new Properties(); p.setProperty("favorites", String.join(",", favorites)); p.setProperty("history", String.join(",", history));
            try (var out = Files.newOutputStream(file)) { p.store(out, "Construct for Space catalog"); }
        } catch (Exception ignored) { /* Session data still works without disk access. */ }
    }
}
