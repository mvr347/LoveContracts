package me.lovelace.lovecontracts.npc.dialog;

import dev.lovelace.lovecore.api.npc.NpcHandle;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.lovelace.lovecontracts.LoveContracts;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The native dialog a player sees when clicking an NPC from npc_dialogs.yml: a vertical list of text buttons,
 * the first being the active quest of this NPC when there is one. Small talk reopens the window with a new line
 * instead of writing to the chat, so spamming it cannot flood the chat.
 */
public final class NpcDialogWindow implements org.bukkit.event.Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern PLAIN_KEY = Pattern.compile("[A-Za-z0-9_\\-.]{1,64}");

    public enum Kind { QUEST, MAIN, GAME, SMALL_TALK, CLOSE }

    /** Payload of the greyed-out talk button. */
    static final String DONE = "done";

    public record Option(Kind kind, String label, String payload, String hint) {
        public Option(Kind kind, String label, String payload) {
            this(kind, label, payload, "");
        }
    }

    /** A quest this NPC is a control point of: its id and the text of the button. */
    public record QuestLine(String questId, String text, boolean ready, String hint) {
        public QuestLine(String questId, String text) {
            this(questId, text, true, "");
        }
    }

    private final LoveContracts plugin;
    private final NpcDialogs dialogs;

    public NpcDialogWindow(LoveContracts plugin, NpcDialogs dialogs) {
        this.plugin = plugin;
        this.dialogs = dialogs;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /** The NPC a player has just opened a menu with: it greeted them and says goodbye when the menu closes. */
    private record Talk(String name, NpcDialogs.Entry entry, boolean greeted) { }

    /** When a player may be greeted by this NPC again: repeated clicks must not print a new hello every time. */
    private final java.util.Map<String, Long> helloUntil = new java.util.concurrent.ConcurrentHashMap<>();

    private final java.util.Map<java.util.UUID, Talk> talking = new java.util.concurrent.ConcurrentHashMap<>();

    private String speaker(NpcHandle npc, NpcDialogs.Entry entry) {
        return npc.name() != null && !npc.name().isBlank() ? MM.escapeTags(MM.stripTags(npc.name())) : entry.id();
    }

    private void say(Player player, String name, String line) {
        if (line == null || line.isBlank()) return;
        player.sendMessage(MM.deserialize("<gold>[" + name + "]</gold> <dark_gray>>></dark_gray> <gray>" + MM.escapeTags(line) + "</gray>"));
    }

    /** Chat greeting when the NPC's menu opens; remembered so the farewell follows when it closes. */
    private void greet(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        String name = speaker(npc, entry);
        String gate = player.getUniqueId() + ":" + entry.id();
        long now = System.currentTimeMillis();
        boolean first = helloUntil.getOrDefault(gate, 0L) <= now;
        if (first) {
            say(player, name, dialogs.pick(player.getUniqueId(), entry, "hello", dialogs.helloOf(entry)));
            helloUntil.put(gate, now + Math.max(0, plugin.getConfig().getInt("npc.hello-cooldown-seconds", 120)) * 1000L);
        }
        talking.put(player.getUniqueId(), new Talk(name, entry, first));
        // Nothing opened (the NPC had no menu for this player): nobody to say goodbye to.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING)
                talking.remove(player.getUniqueId());
        });
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player) || !talking.containsKey(player.getUniqueId())) return;
        // Moving from one menu of the NPC to another also closes the first one: say goodbye only when none is left.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            if (player.getOpenInventory().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) return;
            Talk talk = talking.remove(player.getUniqueId());
            if (talk != null && talk.greeted()) say(player, talk.name(), dialogs.pick(player.getUniqueId(), talk.entry(), "bye", dialogs.byeOf(talk.entry())));
        });
    }

    @org.bukkit.event.EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        talking.remove(event.getPlayer().getUniqueId());
        helloUntil.keySet().removeIf(k -> k.startsWith(event.getPlayer().getUniqueId() + ":"));
    }

    /**
     * The buttons in order: [QUEST] lines, main, game, small talk, close. The game button is left out when there is
     * no game for the NPC or LoveActivities is missing; the main button when the NPC has none.
     */
    public static List<Option> options(NpcDialogs.Entry entry, NpcDialogs.Labels labels, List<QuestLine> quests,
                                       boolean gamesAvailable, boolean smallTalkReady) {
        List<Option> out = new ArrayList<>();
        // Always clickable: without the goods the NPC answers in the chat that they are not here yet.
        for (QuestLine q : quests) out.add(new Option(Kind.QUEST, labels.questPrefix() + q.text(), q.questId()));
        if (entry.main() != NpcDialogs.Main.NONE && !entry.mainLabel().isBlank()) {
            out.add(new Option(Kind.MAIN, entry.mainLabel(), entry.main().name()));
        }
        if (!entry.game().isBlank() && gamesAvailable) {
            out.add(new Option(Kind.GAME, entry.gameLabel().isBlank() ? labels.gameDefault() : entry.gameLabel(), entry.game()));
        }
        // The talk button stays after a talk but is greyed out ("already talked") until the cooldown is over.
        out.add(smallTalkReady ? new Option(Kind.SMALL_TALK, labels.smallTalk(), "")
                : new Option(Kind.SMALL_TALK, labels.smallTalkDone(), DONE));
        out.add(new Option(Kind.CLOSE, labels.close(), ""));
        return out;
    }

    /** NPC replies in the dialog body: quoted and in a calmer colour than the buttons. */
    private static Component speechText(String speech) {
        return MM.deserialize("<gray><italic>\u00ab" + MM.escapeTags(speech) + "\u00bb</italic></gray>");
    }

    /** Empty lines under the speech: they push the buttons down from the text towards the middle of the screen. */
    private Component spacer() {
        int lines = Math.max(0, Math.min(12, plugin.getConfig().getInt("npc.dialog-spacer-lines")));
        return Component.text(" \n".repeat(Math.max(1, lines)));
    }

    /** Player + NPC to the moment they may chat again. */
    private final java.util.Map<String, Long> smallTalkUntil = new java.util.concurrent.ConcurrentHashMap<>();

    private boolean smallTalkReady(Player player, NpcDialogs.Entry entry) {
        Long until = smallTalkUntil.get(player.getUniqueId() + ":" + entry.id());
        return until == null || until <= System.currentTimeMillis();
    }

    /**
     * "How are you?": the NPC answers once in the chat and the window closes (no flicker of a reopened dialog). The
     * button then disappears from this NPC's window for a while, so the line cannot be farmed or used to flood the chat.
     */
    private void smallTalk(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        if (!smallTalkReady(player, entry)) return;
        long cooldown = Math.max(0, plugin.getConfig().getInt("npc.small-talk-cooldown-seconds")) * 1000L;
        smallTalkUntil.put(player.getUniqueId() + ":" + entry.id(), System.currentTimeMillis() + cooldown);
        String line = dialogs.pick(player.getUniqueId(), entry, "talk", entry.smallTalk());
        if (line.isBlank()) return;
        voice(player, entry);
        String name = npc.name() != null && !npc.name().isBlank() ? MM.escapeTags(MM.stripTags(npc.name())) : entry.id();
        player.sendMessage(MM.deserialize("<gold>[" + name + "]</gold> <dark_gray>>></dark_gray> <gray>" + MM.escapeTags(line) + "</gray>"));
    }

    /** Forgets the talk timers of a player who left. */
    public void forget(java.util.UUID player) {
        smallTalkUntil.keySet().removeIf(k -> k.startsWith(player + ":"));
    }

    /** The NPC's own sound when the window opens or it talks (config: sound, sound-pitch per NPC). */
    private void voice(Player player, NpcDialogs.Entry entry) {
        if (entry.sound().isEmpty()) return;
        try {
            player.playSound(player.getLocation(), org.bukkit.Sound.valueOf(entry.sound().toUpperCase(java.util.Locale.ROOT)),
                    0.8f, entry.pitch());
        } catch (IllegalArgumentException unknown) {
            // a typo in the config must not break the window
        }
    }

    private boolean gamesAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("LoveActivities");
    }

    /** Opens the window; {@code line} is what the NPC says, or null for a fresh greeting. */
    public void open(Player player, NpcHandle npc, NpcDialogs.Entry entry, List<QuestLine> quests, String line) {
        if (player == null || !player.isOnline() || npc == null) return;
        String speech = line != null ? line : dialogs.pick(player.getUniqueId(), entry, "greeting", entry.greetings());
        String name = npc.name() != null && !npc.name().isBlank() ? MM.escapeTags(MM.stripTags(npc.name())) : entry.id();
        var options = options(entry, dialogs.labels(), quests.size() > 3 ? quests.subList(0, 3) : quests, gamesAvailable(),
                smallTalkReady(player, entry));

        var callbackOptions = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        List<ActionButton> buttons = new ArrayList<>();
        for (Option option : options) {
            if (option.kind() == Kind.SMALL_TALK && DONE.equals(option.payload())) {
                // No callback: pressing it only closes the window, nothing is said.
                buttons.add(ActionButton.create(MM.deserialize("<dark_gray>" + MM.escapeTags(option.label())), null, 260, null));
                continue;
            }
            buttons.add(ActionButton.create(MM.deserialize(option.kind() == Kind.QUEST
                            ? "<gold>" + MM.escapeTags(option.label()) : "<white>" + MM.escapeTags(option.label())),
                    null, 260, DialogAction.customClick((response, audience) -> {
                        if (!(audience instanceof Player actor) || !actor.getUniqueId().equals(player.getUniqueId())
                                || !plugin.isEnabled()) return;
                        Bukkit.getScheduler().runTask(plugin, () -> act(actor, npc, entry, quests, option));
                    }, callbackOptions)));
        }
        if (line == null) voice(player, entry);
        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(MM.deserialize("<gold>" + name + "</gold>")).pause(false).canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(speechText(speech), 280), DialogBody.plainMessage(spacer(), 280)))
                        .build())
                .type(DialogType.multiAction(buttons, null, 1))));
    }

    private void act(Player player, NpcHandle npc, NpcDialogs.Entry entry, List<QuestLine> quests, Option option) {
        if (!player.isOnline()) return;
        switch (option.kind()) {
            case QUEST -> plugin.getNpcQuestManager().openNpcInteraction(player, option.payload());
            case MAIN -> {
                greet(player, npc, entry);
                if (entry.main() == NpcDialogs.Main.BOARD) plugin.getContractBoard().open(player);
                else plugin.getNpcQuestManager().replayOrdinaryClick(player, npc);
            }
            case GAME -> confirmGame(player, npc, entry);
            case SMALL_TALK -> smallTalk(player, npc, entry);
            case CLOSE -> {
            }
        }
    }

    /** A game with an NPC never starts on one click: the confirm menu says who plays what first. */
    private void confirmGame(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        if (!gamesAvailable()) {
            playGame(player, npc, entry); // says that games are unavailable
            return;
        }
        String label = entry.gameLabel().isBlank() ? dialogs.labels().gameDefault() : entry.gameLabel();
        var lines = new ArrayList<String>();
        lines.add("<dark_gray>Игра с NPC");
        lines.add("  <white>" + MM.escapeTags(speaker(npc, entry)));
        lines.add("");
        lines.add("<dark_gray>\u25aa <gray>Что произойдёт:");
        lines.add("  <gray>" + MM.escapeTags(label) + ", игра начнётся сразу");
        lines.add("");
        lines.add("<green>ЛКМ <dark_gray>\u2014 <gray>начать игру");
        plugin.getContractBoard().confirmCustom(player, "<green>Начать игру", lines,
                () -> playGame(player, npc, entry), () -> { });
    }

    /** Starts the game through LoveActivities' /activities npc, allowed only inside this short metadata window. */
    private void playGame(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        if (!gamesAvailable()) {
            player.sendMessage(MM.deserialize("<yellow>" + MM.escapeTags(dialogs.labels().noGamePlugin()) + "</yellow>"));
            return;
        }
        String key = npc.key();
        if (key == null || !PLAIN_KEY.matcher(key).matches()) return;
        player.setMetadata("npc_play_until", new FixedMetadataValue(plugin, System.currentTimeMillis() + 5_000L));
        try {
            player.performCommand("активности npc " + key + " " + entry.game().toLowerCase(java.util.Locale.ROOT));
        } finally {
            player.removeMetadata("npc_play_until", plugin);
        }
    }
}
