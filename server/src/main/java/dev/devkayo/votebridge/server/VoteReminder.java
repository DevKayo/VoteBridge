package dev.devkayo.votebridge.server;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.Text;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.config.Reminder;
import dev.devkayo.votebridge.common.menu.MenuRenderer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Reminds players who have not voted for a while, on join and then every few
 * minutes. Settings are read on every round, so {@code /vb reload} applies
 * without restarting anything.
 */
final class VoteReminder implements Listener {

    private static final long JOIN_DELAY_TICKS = 100L;
    private static final long CHECK_SECONDS = 60L;
    private static final String USE = "votebridge.use";

    private final Scheduling scheduling;
    private final VoteService service;
    private final Map<String, Long> remindedAt = new ConcurrentHashMap<>();

    VoteReminder(Scheduling scheduling, VoteService service) {
        this.scheduling = scheduling;
        this.service = service;
    }

    Platform.Cancellable start() {
        return scheduling.repeatAsync(() -> scheduling.global(this::round), CHECK_SECONDS, CHECK_SECONDS);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Reminder reminder = service.config().reminder();
        Player player = event.getPlayer();
        if (!reminder.enabled()) {
            return;
        }
        // The interval starts now, so the next round does not remind the player at once.
        remindedAt.put(player.getName().toLowerCase(Locale.ROOT), System.currentTimeMillis());
        if (reminder.onJoin()) {
            scheduling.forPlayer(player, () -> remind(player, System.currentTimeMillis()), JOIN_DELAY_TICKS);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        remindedAt.remove(event.getPlayer().getName().toLowerCase(Locale.ROOT));
    }

    private void round() {
        Reminder reminder = service.config().reminder();
        if (!reminder.enabled() || reminder.intervalMinutes() == 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long interval = Duration.ofMinutes(reminder.intervalMinutes()).toMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Long last = remindedAt.get(player.getName().toLowerCase(Locale.ROOT));
            if (last == null || now - last >= interval) {
                scheduling.forPlayer(player, () -> remind(player, now), 0L);
            }
        }
    }

    private void remind(Player player, long now) {
        Reminder reminder = service.config().reminder();
        List<String> links = service.voteLinks();
        if (!reminder.enabled() || links.isEmpty() || !player.hasPermission(USE) || !due(player, reminder)) {
            return;
        }
        remindedAt.put(player.getName().toLowerCase(Locale.ROOT), now);
        send(player, reminder, links);
    }

    private boolean due(Player player, Reminder reminder) {
        Instant last = service.store().lastVotes(player.getName()).last();
        return last == null || Duration.between(last, Instant.now()).toHours() >= reminder.afterHours();
    }

    private void send(Player player, Reminder reminder, List<String> links) {
        Map<String, String> values = new HashMap<>();
        values.put("player", player.getName());
        values.put("prefix", service.config().messages().prefix());
        String hover = service.message("links-hover");
        for (String line : reminder.message()) {
            if (!line.contains("{link")) {
                Chat.send(player, Text.render(line, values));
                continue;
            }
            for (String link : links) {
                String url = MenuRenderer.normalizeLink(link);
                values.put("link", link);
                values.put("link_short", MenuRenderer.shortLink(url.isEmpty() ? link : url));
                Chat.sendLink(player, Text.render(line, values), url, hover);
            }
        }
    }
}
