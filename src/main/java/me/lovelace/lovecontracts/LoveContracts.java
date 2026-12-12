package me.lovelace.lovecontracts;

import me.lovelace.lovecontracts.command.ContractCommand;
import me.lovelace.lovecontracts.command.LoveContractsAdminCommand;
import me.lovelace.lovecontracts.gui.board.BoardGuiListener;
import me.lovelace.lovecontracts.gui.board.ContractBoard;
import me.lovelace.lovecontracts.integration.NpcBridge;
import me.lovelace.lovecontracts.integration.NpcSettings;
import me.lovelace.lovecontracts.listener.ContractNpcListener;
import me.lovelace.lovecontracts.listener.ContractSignListener;
import me.lovelace.lovecontracts.manager.ContractManager;
import me.lovelace.lovecontracts.manager.ContractRegistry;
import me.lovelace.lovecontracts.manager.MessageManager;
import me.lovelace.lovecontracts.manager.RewardProcessor;
import me.lovelace.lovecontracts.manager.SyncManager;
import me.lovelace.lovecontracts.player.PlayerContractCommand;
import me.lovelace.lovecontracts.player.PlayerContractListener;
import me.lovelace.lovecontracts.player.integration.LoveCoreBridge;
import me.lovelace.lovecontracts.player.manager.PlayerContractManager;
import me.lovelace.lovecontracts.player.storage.PlayerContractDatabase;
import me.lovelace.lovecontracts.player.task.PlayerContractExpirationTask;
import me.lovelace.lovecontracts.service.ContractPlaceholderExpansion;
import me.lovelace.lovecontracts.storage.ContractDatabase;
import me.lovelace.lovecontracts.task.ContractExpirationTask;
import me.lovelace.lovecontracts.task.ContractRotationTask;
import dev.lovelace.lovecore.api.stats.StatBus;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Calendar;
import java.util.Optional;

public final class LoveContracts extends JavaPlugin {

    private static LoveContracts instance;
    private me.lovelace.lovecontracts.service.QuestSidebar questSidebar;
    /** Reloads authored definitions without resetting player progress. Called on the server thread. */
    public void validateContentDefinitions(String kind, java.util.Map<String,Object> definitions) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Main thread required");
        if (kind.equals("contracts")) registry.validateDefinitions(definitions);
        else if (kind.equals("stories")) npcQuestManager.validateDefinitions(definitions);
        else throw new IllegalArgumentException("Unsupported catalogue");
    }
    public void reloadContentDefinitions() {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Main thread required");
        var progress = new java.util.HashMap<java.util.UUID,java.util.Map<String,Integer>>();
        for (var player : Bukkit.getOnlinePlayers()) {
            var values = new java.util.HashMap<String,Integer>();
            for (var contract : contractManager.cachedActiveContracts(player.getUniqueId()))
                if (contract.getCondition() != null && contract.getCondition().isRegistered(player))
                    values.put(contract.getId(), contract.getCondition().getProgress(player));
            progress.put(player.getUniqueId(), values);
        }
        registry.loadFromConfig();
        npcQuestManager.loadFromConfig();
        for (var player : Bukkit.getOnlinePlayers()) {
            for (var entry : progress.getOrDefault(player.getUniqueId(), java.util.Map.of()).entrySet()) {
                var contract = registry.getContract(entry.getKey());
                if (contract != null && contract.getCondition() != null) {
                    contract.getCondition().loadProgress(player.getUniqueId(), entry.getValue());
                    contract.getCondition().register(player);
                }
            }
        }
    }
    public me.lovelace.lovecontracts.service.QuestSidebar getQuestSidebar() { return questSidebar; }

    private ContractDatabase database;
    private ContractRegistry registry;
    private ContractManager contractManager;
    private me.lovelace.lovecontracts.manager.ContractSignManager signManager;
    private RewardProcessor rewardProcessor;
    private SyncManager syncManager;
    private ContractBoard contractBoard;
    private me.lovelace.lovecontracts.service.ChatPromptService chatPrompts;
    private me.lovelace.lovecontracts.npc.builder.ChainBuilder chainBuilder;
    private BoardGuiListener boardGuiListener;
    private me.lovelace.lovecontracts.gui.ContractCreateGUI contractCreateGUI;
    private ContractRotationTask rotationTask;
    private ContractExpirationTask expirationTask;
    private me.lovelace.lovecontracts.manager.FineManager fineManager;
    private MessageManager messageManager;
    private Optional<StatBus> statBus = Optional.empty();
    private final NpcBridge npcBridge = new NpcBridge(this::getConfig, message -> getLogger().warning(message));

    private PlayerContractDatabase playerContractDatabase;
    private PlayerContractManager playerContractManager;
    private PlayerContractExpirationTask playerContractExpirationTask;

    private me.lovelace.lovecontracts.npc.storage.NpcQuestDatabase npcQuestDatabase;
    private me.lovelace.lovecontracts.npc.manager.NpcQuestManager npcQuestManager;
    private final me.lovelace.lovecontracts.service.PlayerStatsCache statsCache = new me.lovelace.lovecontracts.service.PlayerStatsCache();
    private final me.lovelace.lovecontracts.util.PlacedBlockTracker placedBlockTracker =
            new me.lovelace.lovecontracts.util.PlacedBlockTracker(this, 50_000, 60L * 60_000L);
    private me.lovelace.lovecontracts.npc.gui.NpcDialogueGUI npcDialogueGUI;
    private me.lovelace.lovecontracts.npc.dialog.NpcDialogs npcDialogs;
    private me.lovelace.lovecontracts.npc.dialog.NpcDialogWindow npcDialogWindow;
    private me.lovelace.lovecontracts.npc.relation.NpcRelations npcRelations;

    @Override
    public void onEnable() {
        instance = this;

        saveDefaultConfig();
        mergeMissingConfigKeys();
        migrateNpcBinding();
        saveResourceIfMissing("contracts.yml");
        saveResourceIfMissing("messages.yml");
        saveResourceIfMissing("npc_quests.yml");
        saveResourceIfMissing("npc_stories.yml");
        saveResourceIfMissing("npc_dialogs.yml");
        refreshOutdatedData("contracts.yml");
        refreshOutdatedData("npc_quests.yml");
        refreshOutdatedData("npc_stories.yml");
        // 2026-12-12: personal chains carry a data-version too, but nothing ever refreshed the file, so new chains never reached existing servers.
        saveResourceIfMissing("npc_personal.yml");
        refreshOutdatedData("npc_personal.yml");
        loadHeadsConfig(); // сам сохраняет heads.yml при первом запуске, см. ниже

        try {
            database = new ContractDatabase(this);
            database.initialize();
        } catch (Exception e) {
            getLogger().severe("Failed to initialize database: " + e.getMessage());
            e.printStackTrace();
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        try {
            playerContractDatabase = new PlayerContractDatabase(this);
            playerContractDatabase.initialize();
        } catch (Exception e) {
            getLogger().severe("Failed to initialize player contract tables: " + e.getMessage());
            e.printStackTrace();
        }
        migrateEconomy();
        playerContractManager = new PlayerContractManager(this, playerContractDatabase, new LoveCoreBridge());

        npcQuestDatabase = new me.lovelace.lovecontracts.npc.storage.NpcQuestDatabase(this);
        npcQuestDatabase.initialize();
        npcRelations = new me.lovelace.lovecontracts.npc.relation.NpcRelations(this);
        loadNpcDialogs();
        npcQuestManager = new me.lovelace.lovecontracts.npc.manager.NpcQuestManager(this, npcQuestDatabase);
        npcQuestManager.loadFromConfig();
        for (var player : Bukkit.getOnlinePlayers()) npcQuestManager.loadPlayerActiveQuestsFromDb(player.getUniqueId());
        npcDialogueGUI = new me.lovelace.lovecontracts.npc.gui.NpcDialogueGUI(this);

        messageManager = new MessageManager(this);
        registry = new ContractRegistry(this);
        registry.loadFromConfig();

        statBus = Optional.ofNullable(Bukkit.getServicesManager().load(StatBus.class));
        if (statBus.isPresent()) {
            getLogger().info("LoveCore StatBus hooked for metric reporting");
        }

        fineManager = new me.lovelace.lovecontracts.manager.FineManager(this);
        rewardProcessor = new RewardProcessor(this);
        syncManager = new SyncManager(this);
        contractManager = new ContractManager(this);
        signManager = new me.lovelace.lovecontracts.manager.ContractSignManager(this);
        contractBoard = new ContractBoard(this);
        chatPrompts = new me.lovelace.lovecontracts.service.ChatPromptService(this);
        chainBuilder = new me.lovelace.lovecontracts.npc.builder.ChainBuilder(this);
        boardGuiListener = new BoardGuiListener(this);
        contractCreateGUI = new me.lovelace.lovecontracts.gui.ContractCreateGUI(this);

        PluginCommand contractsCmd = getCommand("contracts");
        if (contractsCmd != null) {
            ContractCommand executor = new ContractCommand(this);
            contractsCmd.setExecutor(executor);
            contractsCmd.setTabCompleter(executor);
        }

        PluginCommand adminCmd = getCommand("lovecontractsadmin");
        if (adminCmd != null) {
            LoveContractsAdminCommand admin = new LoveContractsAdminCommand(this);
            adminCmd.setExecutor(admin);
            adminCmd.setTabCompleter(admin);
        }

        PluginCommand pcontractCmd = getCommand("pcontract");
        if (pcontractCmd != null) {
            PlayerContractCommand executor = new PlayerContractCommand(this, playerContractManager, contractBoard);
            pcontractCmd.setExecutor(executor);
            pcontractCmd.setTabCompleter(executor);
        }

        Bukkit.getPluginManager().registerEvents(new me.lovelace.lovecontracts.listener.PlayerQuitListener(this), this);
        Bukkit.getPluginManager().registerEvents(new me.lovelace.lovecontracts.listener.FineCollectionListener(this), this);
        Bukkit.getPluginManager().registerEvents(new ContractSignListener(this), this);
        registerNpcListener();
        Bukkit.getPluginManager().registerEvents(boardGuiListener, this);
        Bukkit.getPluginManager().registerEvents(contractBoard, this);
        Bukkit.getPluginManager().registerEvents(chatPrompts, this);
        Bukkit.getPluginManager().registerEvents(contractCreateGUI, this);
        Bukkit.getPluginManager().registerEvents(placedBlockTracker, this);
        Bukkit.getPluginManager().registerEvents(npcQuestManager, this);
        Bukkit.getPluginManager().registerEvents(new PlayerContractListener(playerContractManager), this);

        me.lovelace.lovecontracts.service.ContractAchievementRewards.startDelivery(this);
        questSidebar = new me.lovelace.lovecontracts.service.QuestSidebar(this);
        for (var player : Bukkit.getOnlinePlayers()) contractManager.loadActiveContractForPlayer(player);
        signManager.updateAllSigns();

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new ContractPlaceholderExpansion(this).register();
            getLogger().info("PlaceholderAPI hooked");
        }

        rotationTask = new ContractRotationTask(this);
        if (getConfig().getBoolean("rotation.enabled", false)) {
            scheduleRotationTask();
            contractManager.startRotationTask();
        }
        expirationTask = new ContractExpirationTask(this);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, expirationTask, 20L * 60, 20L * 60);
        Bukkit.getScheduler().runTaskTimer(this, () -> npcQuestManager.checkExpirations(), 20L * 60, 20L * 60);

        playerContractExpirationTask = new PlayerContractExpirationTask(playerContractManager);
        long pcontractIntervalTicks = 20L * 60 * getConfig().getInt("player-contracts.expiration-check-interval-minutes", 5);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, playerContractExpirationTask,
                pcontractIntervalTicks, pcontractIntervalTicks);

        getLogger().info("LoveContracts v" + getPluginMeta().getVersion() + " enabled — "
                + npcQuestManager.allQuests().size() + " quests loaded");
    }

    /**
     * {@link #saveResource(String, boolean)} с {@code replace=false} логирует WARNING
     * на каждый рестарт сервера, если файл уже существует — это штатное поведение
     * Bukkit, а не ошибка, но оно засоряет консоль. Извлекаем ресурс только один раз,
     * при первом запуске.
     */
    /** Legacy key -> its replacement and the bundled default the replacement gets. */
    private static final java.util.Map<String, String> RENAMED_KEYS = java.util.Map.of(
            "player-contracts.min-gold-reward", "player-contracts.min-reward",
            "player-contracts.max-gold-reward", "player-contracts.max-reward");

    /**
     * saveDefaultConfig() never touches an existing config.yml, so a server set up before economy v2 had no
     * {@code economy} section at all. Keys missing from the file are added from the jar (values already in the file
     * are never overwritten). The two renamed bounds of player orders are moved to the new keys with the bundled
     * defaults: the old values (10 / 100 000, or 100 / 1 000 000) were only ever the old defaults.
     */
    private void mergeMissingConfigKeys() {
        try (java.io.InputStream in = getResource("config.yml")) {
            if (in == null) return;
            org.bukkit.configuration.file.YamlConfiguration jar = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            org.bukkit.configuration.file.FileConfiguration cfg = getConfig();
            java.util.List<String> changes = new java.util.ArrayList<>();
            for (java.util.Map.Entry<String, String> e : RENAMED_KEYS.entrySet()) {
                if (cfg.contains(e.getKey())) {
                    cfg.set(e.getKey(), null);
                    cfg.set(e.getValue(), jar.get(e.getValue()));
                    changes.add(e.getKey() + " -> " + e.getValue());
                }
            }
            for (String key : jar.getKeys(true)) {
                if (jar.isConfigurationSection(key) || cfg.contains(key)) continue;
                cfg.set(key, jar.get(key));
                changes.add("+" + key);
            }
            if (!changes.isEmpty()) {
                saveConfig();
                getLogger().info("config.yml: updated to the current layout (" + changes.size() + " keys): "
                        + String.join(", ", changes));
            }
        } catch (java.io.IOException | RuntimeException e) {
            getLogger().warning("Could not merge new config keys: " + e.getMessage());
        }
    }

    /** Moves the numeric {@code npc.id} of older configs into {@code npc.key} (see {@link NpcSettings}). */
    private void migrateNpcBinding() {
        if (NpcSettings.migrateLegacyBinding(getConfig())) {
            saveConfig();
            getLogger().info("config.yml: npc.id -> npc.key (" + NpcSettings.boundKey(getConfig()) + ")");
        }
    }

    /**
     * NpcClickEvent lives in LoveCore; without it the class cannot even be linked, so the listener is registered
     * defensively and the NPC board is simply off. Which provider is used is decided per click, not here.
     */
    private void registerNpcListener() {
        try {
            Bukkit.getPluginManager().registerEvents(new ContractNpcListener(this, npcBridge), this);
        } catch (LinkageError loveCoreMissing) {
            getLogger().warning("LoveCore API is not available: the contract-board NPC is disabled");
            return;
        }
        // LoveEssential finishes its NPC data asynchronously and registers the provider a second or two after the
        // first tick (2026-11-30: the check on the first tick logged a false "disabled" warning every start).
        // The provider is looked up on every use, so nothing is lost meanwhile: check quietly and warn only if it
        // is still missing after the grace period.
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (npcBridge.boundKey() != null) {
                npcBridge.provider();
            }
        }, 20L * 30L);
    }

    /**
     * Replaces a data file whose {@code data-version} is older than the one in the jar. The old file is kept as
     * {@code <name>.bak-<millis>}: saveResourceIfMissing never touched existing files, so balance fixes in the jar
     * (for example the economy v2 rewards) silently never reached a server that already had the file.
     */
    private void refreshOutdatedData(String name) {
        java.io.File file = new java.io.File(getDataFolder(), name);
        try (java.io.InputStream bundled = getResource(name)) {
            if (bundled == null || !file.exists()) return;
            int jarVersion = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(bundled, java.nio.charset.StandardCharsets.UTF_8)).getInt("data-version", 0);
            int diskVersion = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file).getInt("data-version", 0);
            if (diskVersion >= jarVersion) return;
            java.io.File backup = new java.io.File(getDataFolder(), name + ".bak-" + System.currentTimeMillis());
            java.nio.file.Files.copy(file.toPath(), backup.toPath());
            saveResource(name, true);
            getLogger().warning(name + ": data-version " + diskVersion + " -> " + jarVersion
                    + ", file replaced by the bundled one (old copy: " + backup.getName() + "). Re-apply custom edits if any.");
        } catch (java.io.IOException e) {
            getLogger().warning("Could not refresh " + name + ": " + e.getMessage());
        }
    }

    private void saveResourceIfMissing(String name) {
        if (!new java.io.File(getDataFolder(), name).exists()) {
            saveResource(name, false);
        }
    }

    private void scheduleRotationTask() {
        String rotationTime = getConfig().getString("rotation.time", "00:00");
        try {
            String[] parts = rotationTime.split(":");
            int hour = Integer.parseInt(parts[0]);
            int minute = Integer.parseInt(parts[1]);

            Calendar now = Calendar.getInstance();
            Calendar next = Calendar.getInstance();
            next.set(Calendar.HOUR_OF_DAY, hour);
            next.set(Calendar.MINUTE, minute);
            next.set(Calendar.SECOND, 0);
            next.set(Calendar.MILLISECOND, 0);

            if (!next.after(now)) {
                next.add(Calendar.DAY_OF_MONTH, 1);
            }

            long delayTicks = Math.max(20L, (next.getTimeInMillis() - now.getTimeInMillis()) / 50L);
            long periodTicks = 24L * 60 * 60 * 20;

            Bukkit.getScheduler().runTaskTimerAsynchronously(this, rotationTask, delayTicks, periodTicks);
            getLogger().info("Rotation scheduled for " + rotationTime + " (in " + (delayTicks / 20) + "s)");
        } catch (Exception e) {
            getLogger().warning("Failed to schedule rotation: " + e.getMessage());
        }
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        if (questSidebar != null) questSidebar.close();
        if (npcQuestManager != null) npcQuestManager.close();
        if (npcRelations != null) npcRelations.close();
        if (contractManager != null) contractManager.shutdown();
        if (registry != null) registry.shutdown();
        if (fineManager != null) fineManager.shutdown();
        if (playerContractDatabase != null) playerContractDatabase.close();
        if (npcQuestDatabase != null) npcQuestDatabase.close();
        if (database != null) database.close();
        getLogger().info("LoveContracts disabled");
    }

    private org.bukkit.configuration.file.FileConfiguration headsConfig;

    public void loadHeadsConfig() {
        java.io.File headsFile = new java.io.File(getDataFolder(), "heads.yml");
        if (!headsFile.exists()) {
            saveResource("heads.yml", false);
        }
        migrateHeadsFile(headsFile);
        headsConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(headsFile);
    }

    /** 2026-12-10: swaps the dead "next page" texture in an existing server heads.yml (a copy is kept as heads.yml.bak). */
    private void migrateHeadsFile(java.io.File headsFile) {
        try {
            String text = java.nio.file.Files.readString(headsFile.toPath(), java.nio.charset.StandardCharsets.UTF_8);
            String fixed = me.lovelace.lovecontracts.util.HeadTextureValue.migrateDeadNext(text);
            if (fixed.equals(text)) return;
            java.nio.file.Files.writeString(new java.io.File(getDataFolder(), "heads.yml.bak").toPath(), text,
                    java.nio.charset.StandardCharsets.UTF_8);
            java.nio.file.Files.writeString(headsFile.toPath(), fixed, java.nio.charset.StandardCharsets.UTF_8);
            getLogger().info("heads.yml: replaced the dead next-page texture (backup: heads.yml.bak)");
        } catch (java.io.IOException e) {
            getLogger().warning("heads.yml migration skipped: " + e.getMessage());
        }
    }

    public org.bukkit.configuration.file.FileConfiguration getHeadsConfig() {
        if (headsConfig == null) {
            loadHeadsConfig();
        }
        return headsConfig;
    }

    public static LoveContracts getInstance() { return instance; }
    /**
     * Rescales stored amounts (fines, open player contracts, pending payouts) once when LoveCore's
     * {@code economy.scale-version} is higher than the one the database was written under.
     * A copy of the database file is made first.
     */
    private void migrateEconomy() {
        var economy = me.lovelace.lovecontracts.util.CoinFormat.tryEconomy();
        if (economy.isEmpty()) return;
        int target = economy.get().economyScaleVersion();
        double factor = getConfig().getDouble("economy.migration.factor", 5.0);
        try (java.sql.Connection conn = database.getConnection()) {
            if (me.lovelace.lovecontracts.storage.EconomyMigration.needsRescale(conn, target)) {
                try (java.sql.Statement st = conn.createStatement()) {
                    st.execute("PRAGMA wal_checkpoint(TRUNCATE)");
                }
                java.io.File db = new java.io.File(getDataFolder(), getConfig().getString("database.file", "contracts.db"));
                java.io.File backup = new java.io.File(getDataFolder(), db.getName() + ".pre-economy-v" + target);
                if (!backup.exists()) {
                    java.nio.file.Files.copy(db.toPath(), backup.toPath());
                    getLogger().info("Economy migration: database copy saved to " + backup.getName());
                }
            }
            me.lovelace.lovecontracts.storage.EconomyMigration.migrate(conn, target, factor, getLogger());
        } catch (Exception e) {
            getLogger().log(java.util.logging.Level.SEVERE,
                    "Economy migration failed - amounts were NOT rescaled; restore from *.pre-economy-v* if needed", e);
        }
    }

    public ContractDatabase getDatabase() { return database; }
    public ContractRegistry getRegistry() { return registry; }
    public ContractManager getContractManager() { return contractManager; }
    public me.lovelace.lovecontracts.manager.ContractSignManager getSignManager() { return signManager; }
    public RewardProcessor getRewardProcessor() { return rewardProcessor; }
    public SyncManager getSyncManager() { return syncManager; }
    public ContractBoard getContractBoard() { return contractBoard; }
    public me.lovelace.lovecontracts.service.ChatPromptService getChatPrompts() { return chatPrompts; }
    public me.lovelace.lovecontracts.npc.builder.ChainBuilder getChainBuilder() { return chainBuilder; }
    public BoardGuiListener getBoardGuiListener() { return boardGuiListener; }
    public me.lovelace.lovecontracts.gui.ContractCreateGUI getContractCreateGUI() { return contractCreateGUI; }
    public PlayerContractDatabase getPlayerContractDatabase() { return playerContractDatabase; }
    public PlayerContractManager getPlayerContractManager() { return playerContractManager; }
    public me.lovelace.lovecontracts.service.PlayerStatsCache getStatsCache() { return statsCache; }
    public me.lovelace.lovecontracts.util.PlacedBlockTracker getPlacedBlockTracker() { return placedBlockTracker; }
    public me.lovelace.lovecontracts.npc.manager.NpcQuestManager getNpcQuestManager() { return npcQuestManager; }
    public me.lovelace.lovecontracts.npc.gui.NpcDialogueGUI getNpcDialogueGUI() { return npcDialogueGUI; }
    public me.lovelace.lovecontracts.npc.dialog.NpcDialogs getNpcDialogs() { return npcDialogs; }
    public me.lovelace.lovecontracts.npc.relation.NpcRelations getNpcRelations() { return npcRelations; }
    public me.lovelace.lovecontracts.npc.dialog.NpcDialogWindow getNpcDialogWindow() { return npcDialogWindow; }

    /** Reads npc_dialogs.yml (what each NPC says and which buttons it has); also used by the reload command. */
    public void loadNpcDialogs() {
        var bundled = getResource("npc_dialogs.yml");
        var defaults = bundled == null ? new org.bukkit.configuration.file.YamlConfiguration()
                : org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(bundled, java.nio.charset.StandardCharsets.UTF_8));
        npcDialogs = me.lovelace.lovecontracts.npc.dialog.NpcDialogs.loadMerged(
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.File(getDataFolder(), "npc_dialogs.yml")),
                defaults);
        // A reload builds a new window: the old one must stop listening, or every farewell would be said twice.
        if (npcDialogWindow != null) org.bukkit.event.HandlerList.unregisterAll(npcDialogWindow);
        npcDialogWindow = new me.lovelace.lovecontracts.npc.dialog.NpcDialogWindow(this, npcDialogs);
    }
    public me.lovelace.lovecontracts.manager.FineManager getFineManager() { return fineManager; }
    public MessageManager getMessageManager() { return messageManager; }
    public Optional<StatBus> getStatBus() { return statBus; }
    public NpcBridge getNpcBridge() { return npcBridge; }
}
