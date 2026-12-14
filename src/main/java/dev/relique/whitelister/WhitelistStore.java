package dev.relique.whitelister;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Logger;

/** Own whitelist storage (whitelist.yml). Name based, case-insensitive. */
public final class WhitelistStore {
    public record Entry(String name, long owner, long added) {}

    private final File file;
    private final Logger log;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public WhitelistStore(File file, Logger log) {
        this.file = file;
        this.log = log;
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public synchronized void load() {
        entries.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (Map<?, ?> m : y.getMapList("players")) {
            Object n = m.get("name");
            if (n == null) continue;
            String name = n.toString();
            entries.put(key(name), new Entry(name, num(m.get("owner")), num(m.get("added"))));
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Entry e : entries.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", e.name());
            m.put("owner", e.owner());
            m.put("added", e.added());
            list.add(m);
        }
        y.set("players", list);
        try {
            y.save(file);
        } catch (IOException ex) {
            log.severe("Could not save whitelist.yml: " + ex.getMessage());
        }
    }

    public synchronized boolean isWhitelisted(String name) { return entries.containsKey(key(name)); }
    public synchronized Entry get(String name) { return entries.get(key(name)); }

    public synchronized boolean add(String name, long owner) {
        if (entries.containsKey(key(name))) return false;
        entries.put(key(name), new Entry(name, owner, System.currentTimeMillis()));
        save();
        return true;
    }

    public synchronized Entry remove(String name) {
        Entry e = entries.remove(key(name));
        if (e != null) save();
        return e;
    }

    /** Removes every entry owned by this Discord user and returns what was removed. */
    public synchronized List<Entry> removeAllOwnedBy(long owner) {
        List<Entry> removed = new ArrayList<>();
        Iterator<Entry> it = entries.values().iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (e.owner() == owner) { removed.add(e); it.remove(); }
        }
        if (!removed.isEmpty()) save();
        return removed;
    }

    public synchronized int countOwned(long owner) {
        int c = 0;
        for (Entry e : entries.values()) if (e.owner() == owner) c++;
        return c;
    }

    public synchronized List<Entry> all() { return new ArrayList<>(entries.values()); }

    public synchronized List<Entry> ownedBy(long owner) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) if (e.owner() == owner) out.add(e);
        return out;
    }
}
