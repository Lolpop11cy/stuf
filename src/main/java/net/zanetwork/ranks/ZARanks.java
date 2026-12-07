package net.zanetwork.ranks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class ZARanks extends JavaPlugin implements Listener {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile boolean polling = false;
    private int taskId = -1;
    private boolean warnedKey = false;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        schedule();
    }

    @Override
    public void onDisable() {
        if (taskId != -1) getServer().getScheduler().cancelTask(taskId);
    }

    private void schedule() {
        if (taskId != -1) getServer().getScheduler().cancelTask(taskId);
        long ticks = Math.max(10, getConfig().getLong("poll-seconds", 30)) * 20L;
        taskId = getServer().getScheduler().runTaskTimerAsynchronously(this, this::poll, 100L, ticks).getTaskId();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        // a buyer who was not online yet gets their rank right after joining
        getServer().getScheduler().runTaskLaterAsynchronously(this, this::poll, 60L);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            schedule();
            sender.sendMessage("ZARanks config reloaded.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("poll")) {
            getServer().getScheduler().runTaskAsynchronously(this, this::poll);
            sender.sendMessage("Checking the store now.");
            return true;
        }
        return false;
    }

    private void poll() {
        if (polling) return;
        polling = true;
        try {
            String base = getConfig().getString("api-url", "").replaceAll("/+$", "");
            String key = getConfig().getString("plugin-key", "");
            if (base.isEmpty() || key.isEmpty() || key.startsWith("PASTE_") || base.contains("YOUR-SITE")) {
                if (!warnedKey) { getLogger().warning("Set api-url and plugin-key in config.yml, then run /zaranks reload."); warnedKey = true; }
                return;
            }
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/api/plugin"))
                    .header("Authorization", "Bearer " + key).timeout(Duration.ofSeconds(15)).GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) { getLogger().warning("Store answered " + res.statusCode() + ". Check plugin-key."); return; }
            JsonArray items = JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonArray("items");
            JsonArray done = new JsonArray();
            for (JsonElement el : items) {
                JsonObject o = el.getAsJsonObject();
                boolean ok = getServer().getScheduler().callSyncMethod(this, () -> apply(o)).get();
                if (ok) done.add(o.get("id").getAsString());
            }
            if (done.size() > 0) {
                JsonObject body = new JsonObject();
                body.add("ids", done);
                HttpRequest ack = HttpRequest.newBuilder(URI.create(base + "/api/plugin"))
                        .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(15)).POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
                http.send(ack, HttpResponse.BodyHandlers.ofString());
            }
        } catch (Exception ex) {
            getLogger().warning("Store check failed: " + ex.getMessage());
        } finally {
            polling = false;
        }
    }

    /** Runs on the main thread. Returns true when the item is finished and can be removed from the queue. */
    private boolean apply(JsonObject o) {
        String name = o.get("username").getAsString();
        String rank = o.get("rank").getAsString();
        String action = o.get("action").getAsString();
        if (!name.matches("[A-Za-z0-9_]{3,16}")) return true;
        if (!action.equals("grant") && !action.equals("revoke")) return true;
        ConfigurationSection s = getConfig().getConfigurationSection("ranks." + rank);
        if (s == null) { getLogger().warning("No config for rank '" + rank + "'."); return true; }

        Player online = Bukkit.getPlayerExact(name);
        if (online == null && Bukkit.getOfflinePlayerIfCached(name) == null) return false; // never joined yet, retry later

        String command = s.getString(action.equals("grant") ? "grant-command" : "revoke-command", "");
        if (command.isBlank()) return true;
        boolean ok = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", name));
        if (ok && action.equals("grant")) {
            String msg = getConfig().getString("broadcast", "");
            if (!msg.isBlank()) {
                Bukkit.broadcast(LegacyComponentSerializer.legacyAmpersand().deserialize(
                        msg.replace("{player}", name).replace("{rank}", s.getString("display", rank))));
            }
        }
        getLogger().info(action + " " + rank + " for " + name + (ok ? " done" : " FAILED"));
        return ok;
    }
}
