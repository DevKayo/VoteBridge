package dev.devkayo.votebridge.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The admin window and the reminders, against a server that only knows what they ask for. */
class WindowsAndRemindersTest {

    private static final String REMINDER = """
            vote-links: ["https://example.org/vote/abc"]
            reminder: { enabled: true, on-join: %s, message: ["vote please"] }
            """;

    @TempDir
    Path folder;

    private final List<String> sent = new ArrayList<>();
    private final List<Runnable> delayed = new ArrayList<>();
    private boolean admin = true;
    private int closed;
    private Runnable round;

    private final Player player = fake(Player.class, call -> switch (call.name()) {
        case "getName" -> "Steve";
        case "hasPermission" -> admin;
        case "sendMessage" -> {
            sent.add(String.valueOf(call.arguments()[0]));
            yield null;
        }
        case "closeInventory" -> {
            closed++;
            yield null;
        }
        default -> null;
    });

    private final Scheduling scheduling = new Scheduling() {
        @Override
        public void global(Runnable task) {
            task.run();
        }

        @Override
        public void forPlayer(Player target, Runnable task, long delayTicks) {
            if (delayTicks > 0) {
                delayed.add(task);
            } else {
                task.run();
            }
        }

        @Override
        public void async(Runnable task) {
            task.run();
        }

        @Override
        public Platform.Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
            round = task;
            return () -> { };
        }
    };

    private record Call(String name, Object[] arguments) {
    }

    @BeforeEach
    void server() throws ReflectiveOperationException {
        useServer(fake(Server.class, call -> switch (call.name()) {
            case "getOnlinePlayers" -> List.of(player);
            case "getName", "getVersion", "getBukkitVersion" -> "test";
            case "getLogger" -> java.util.logging.Logger.getAnonymousLogger();
            case "createInventory" -> inventory((InventoryHolder) call.arguments()[0]);
            default -> null;
        }));
    }

    @AfterEach
    void noServer() throws ReflectiveOperationException {
        useServer(null);
    }

    @Test
    void withoutOnJoinTheFirstReminderWaitsForTheInterval() {
        assertEquals(0, remindersAfterJoin(REMINDER.formatted(false)));
    }

    @Test
    void aRoundRightAfterTheJoinDoesNotRemindTwice() {
        assertEquals(1, remindersAfterJoin(REMINDER.formatted(true)));
    }

    @Test
    void nobodyIsRemindedWithoutARealLink() {
        assertEquals(0, remindersAfterJoin("reminder: { enabled: true, message: [\"vote please\"] }"));
    }

    @Test
    void openWindowsAreClosedWithThePlugin() {
        MenuListener listener = new MenuListener(null, null);
        AdminMenu menu = new AdminMenu("t", 3);
        listener.onOpen(new InventoryOpenEvent(null) {
            @Override
            public Inventory getInventory() {
                return menu.getInventory();
            }
        });

        listener.closeAll();
        assertEquals(1, closed);
        listener.closeAll();
        assertEquals(1, closed);
    }

    @Test
    void aClickAfterLosingThePermissionDoesNothing() {
        AdminGui gui = new AdminGui(null, scheduling);
        AdminMenu menu = new AdminMenu("t", 3);
        List<ClickType> clicks = new ArrayList<>();
        menu.set(4, null, clicks::add);

        gui.click(player, menu, 4, ClickType.LEFT);
        runDelayed();
        assertEquals(List.of(ClickType.LEFT), clicks);

        admin = false;
        gui.click(player, menu, 4, ClickType.LEFT);
        runDelayed();
        assertEquals(1, clicks.size());
        assertEquals(1, closed);
    }

    @Test
    void placeholdersKnowTheTopVotersAndTheParty() {
        VoteService service = service("vote-party: { enabled: true, votes-needed: 10 }");
        service.store().addVote("Alex", MilestonePeriod.TOTAL);
        service.store().addVote("Alex", MilestonePeriod.TOTAL);
        service.store().addVote("Steve", MilestonePeriod.TOTAL);
        service.store().addPartyVote(10);
        VotePlaceholders placeholders = new VotePlaceholders(service, "test");

        Map<String, String> expected = Map.of("top_1_name", "Alex", "top_1_votes", "2", "top_2_name", "Steve",
                "top_3_name", "-", "top_3_votes", "0", "party_votes", "1", "party_needed", "10", "party_left", "9");
        expected.forEach((key, value) -> assertEquals(value, placeholders.onRequest(null, key), key));
    }

    private int remindersAfterJoin(String yaml) {
        VoteReminder reminder = new VoteReminder(scheduling, service(yaml));
        reminder.start();
        reminder.onJoin(new PlayerJoinEvent(player, (String) null));
        round.run();
        runDelayed();
        return sent.size();
    }

    private void runDelayed() {
        List<Runnable> due = List.copyOf(delayed);
        delayed.clear();
        due.forEach(Runnable::run);
    }

    private VoteService service(String yaml) {
        PluginConfig config = ConfigLoader.parse(Yaml.read(new StringReader(yaml)));
        TestPlatform platform = new TestPlatform();
        return new VoteService(platform, new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC()),
                new RewardEngine(new PlatformDispatcher(platform)), config);
    }

    private Inventory inventory(InventoryHolder holder) {
        return fake(Inventory.class, call -> switch (call.name()) {
            case "getHolder" -> holder;
            case "getViewers" -> List.of(player);
            case "getSize" -> 27;
            default -> null;
        });
    }

    private static void useServer(Server server) throws ReflectiveOperationException {
        Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        field.set(null, server);
    }

    private static <T> T fake(Class<T> type, Function<Call, Object> answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (self, method, arguments) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == arguments[0];
                    default -> answers.apply(new Call(method.getName(), arguments));
                }));
    }
}
