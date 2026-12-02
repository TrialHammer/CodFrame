package com.ghostchu.codframe;

import com.alessiodp.lastloginapi.api.LastLogin;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

public final class CodFrame extends JavaPlugin implements Listener {
    private final NamespacedKey KEY = new NamespacedKey(this, "owner");
    private final NamespacedKey NAME_KEY = new NamespacedKey(this, "owner_name");
    private final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private final ConcurrentHashMap<UUID, String> nameCache = new ConcurrentHashMap<>();
    private final Set<UUID> pendingLookups = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean nameLookupWarning = new AtomicBoolean();
    private final AtomicBoolean migrationWarning = new AtomicBoolean();

    /**
     * Legacy HammerCore item-frame-lock storage. HammerCore builds its keys with
     * {@code new NamespacedKey(plugin, key)}, which lowercases the key, so the
     * values on disk are {@code hammercore:owneruuid}, {@code hammercore:ownerusername}
     * and {@code hammercore:header}.
     */
    private final NamespacedKey LEGACY_OWNER_UUID = new NamespacedKey("hammercore", "owneruuid");
    private final NamespacedKey LEGACY_OWNER_NAME = new NamespacedKey("hammercore", "ownerusername");
    private final NamespacedKey LEGACY_HEADER = new NamespacedKey("hammercore", "header");

    private boolean migrateHammerCore;
    private YamlConfiguration settings;
    private Function<UUID, String> lastLoginNames;

    @Override
    public void onEnable() {
        settings = loadSettings();
        migrateHammerCore = settings.getBoolean("migration.hammercore", true);

        var loginPlugin = getServer().getPluginManager().getPlugin("LastLoginAPI");
        if (loginPlugin != null && loginPlugin.isEnabled()) {
            try {
                lastLoginNames = LastLoginNames.lookup();
            } catch (RuntimeException | LinkageError exception) {
                getLogger().warning("LastLoginAPI is unavailable; using local player names.");
            }
        }

        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        lastLoginNames = null;
        pendingLookups.clear();
        nameCache.clear();
    }

    private YamlConfiguration loadSettings() {
        try {
            byte[] bundled = ConfigYaml.resource(this, "config.yml");
            try {
                var candidate = ConfigYaml.prepare(getDataFolder().toPath().resolve("config.yml"), bundled,
                        "config-version", Set.of(), (yaml, version) -> {});
                candidate.save(getLogger());
                return candidate.yaml();
            } catch (IOException e) {
                getLogger().warning("Could not load or upgrade config.yml (" + e.getMessage()
                        + "). Using bundled settings until the file is fixed.");
                return ConfigYaml.parse(bundled, "bundled config.yml");
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not read bundled config.yml", e);
        }
    }

    /**
     * Reads the CodFrame owner without touching the frame. Kept side-effect free
     * so other plugins may call it from any thread that already owns the entity.
     */
    public Optional<UUID> queryProtection(ItemFrame frame) {
        var data = frame.getPersistentDataContainer();
        String dat = data.has(KEY, PersistentDataType.STRING) ? data.get(KEY, PersistentDataType.STRING) : null;
        if (dat == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(dat));
        } catch (IllegalArgumentException ignored) {
            // Event handlers still protect the frame if there is an unreadable lock marker.
            return Optional.empty();
        }
    }

    /**
     * Returns the CodFrame owner, importing a legacy HammerCore lock on the way if
     * one exists. Must be called from the thread that owns the frame's region.
     */
    private Optional<UUID> resolveProtection(ItemFrame frame) {
        Optional<UUID> current = queryProtection(frame);
        if (current.isPresent()) {
            return current;
        }
        return migrateLegacyProtection(frame);
    }

    private boolean hasLockMarker(ItemFrame frame) {
        var data = frame.getPersistentDataContainer();
        return data.has(KEY) || data.has(LEGACY_OWNER_UUID) || data.has(LEGACY_OWNER_NAME);
    }

    private boolean isLocked(ItemFrame frame) {
        return resolveProtection(frame).isPresent() || hasLockMarker(frame);
    }

    /**
     * Converts a HammerCore item-frame lock into CodFrame's own format.
     *
     * <p>HammerCore stored the owner UUID as a two-element {@code LONG_ARRAY} plus the
     * owner name as a string. CodFrame keeps a single {@code owner} UUID string and an
     * auxiliary {@code owner_name} so the owner can still be displayed after a restart
     * without LastLoginAPI. Legacy keys are removed only once the CodFrame entry has
     * been written, so a failed migration never loses the original data.</p>
     */
    private Optional<UUID> migrateLegacyProtection(ItemFrame frame) {
        if (!migrateHammerCore) {
            return Optional.empty();
        }

        PersistentDataContainer data = frame.getPersistentDataContainer();
        long[] rawUuid = data.has(LEGACY_OWNER_UUID, PersistentDataType.LONG_ARRAY)
                ? data.get(LEGACY_OWNER_UUID, PersistentDataType.LONG_ARRAY) : null;
        String legacyName = data.has(LEGACY_OWNER_NAME, PersistentDataType.STRING)
                ? data.get(LEGACY_OWNER_NAME, PersistentDataType.STRING) : null;

        UUID owner;
        if (rawUuid != null) {
            if (rawUuid.length != 2) {
                reportUnresolvedLock(frame);
                return Optional.empty();
            }
            owner = new UUID(rawUuid[0], rawUuid[1]);
        } else if (legacyName != null && !legacyName.isBlank()) {
            // Defensive fallback for a partially written HammerCore record. Resolving a
            // name is only possible when the server already knows that player.
            OfflinePlayer offlineOwner = Bukkit.getOfflinePlayerIfCached(legacyName);
            if (offlineOwner == null || !offlineOwner.hasPlayedBefore() && !offlineOwner.isOnline()) {
                reportUnresolvedLock(frame);
                return Optional.empty();
            }
            owner = offlineOwner.getUniqueId();
        } else {
            return Optional.empty();
        }

        data.set(KEY, PersistentDataType.STRING, owner.toString());
        if (legacyName != null && !legacyName.isBlank()) {
            data.set(NAME_KEY, PersistentDataType.STRING, legacyName);
            nameCache.put(owner, legacyName);
        }
        data.remove(LEGACY_OWNER_UUID);
        data.remove(LEGACY_OWNER_NAME);
        data.remove(LEGACY_HEADER);

        // HammerCore protected frames through event cancellation only; CodFrame also
        // freezes and invulnerates them, so apply those flags during the migration.
        frame.setFixed(true);
        frame.setInvulnerable(true);

        getLogger().info("Migrated HammerCore frame protection at " + describe(frame)
                + " to CodFrame (owner " + (legacyName != null ? legacyName : owner) + ")");
        return Optional.of(owner);
    }

    private void reportUnresolvedLock(ItemFrame frame) {
        if (migrationWarning.compareAndSet(false, true)) {
            getLogger().warning("An unreadable frame lock was kept in place at " + describe(frame));
        }
    }

    private static String describe(ItemFrame frame) {
        return frame.getWorld().getName() + " " + frame.getLocation().getBlockX()
                + "," + frame.getLocation().getBlockY() + "," + frame.getLocation().getBlockZ();
    }

    public boolean claimProtection(ItemFrame frame, UUID uuid) {
        if (uuid == null || isLocked(frame)) {
            return false;
        }
        frame.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, uuid.toString());
        frame.setFixed(true);
        frame.setInvulnerable(true);
        return true;
    }

    public boolean removeProtection(ItemFrame frame, UUID uuid) {
        if (uuid == null || resolveProtection(frame).filter(uuid::equals).isEmpty()) return false;
        clearProtection(frame);
        return true;
    }

    private void clearProtection(ItemFrame frame) {
        frame.setFixed(false);
        var data = frame.getPersistentDataContainer();
        data.remove(KEY);
        data.remove(NAME_KEY);
        data.remove(LEGACY_OWNER_UUID);
        data.remove(LEGACY_OWNER_NAME);
        data.remove(LEGACY_HEADER);
        frame.setInvulnerable(false);
    }

    public void openBook(ItemFrame frame, Player player) {
        if (frame.getItem().getItemMeta() instanceof BookMeta meta) {
            Component author = meta.author();
            Component title = meta.title();
            if (author == null) {
                author = message("messages.book.anonymous");
            }
            if (title == null) {
                title = message("messages.book.no-title");
            }
            player.openBook(Book.book(title, author, meta.pages()));
        }
    }

    public void playerDoProtection(Player player, ItemFrame frame) {
        if (!player.hasPermission("codframe.use")) return;
        frame.getScheduler().run(this, task -> {
            if (claimProtection(frame, player.getUniqueId())) {
                frame.getPersistentDataContainer().set(NAME_KEY, PersistentDataType.STRING, player.getName());
                nameCache.put(player.getUniqueId(), player.getName());
                player.sendMessage(message("messages.frame.success-set"));
            } else {
                UUID owner = resolveProtection(frame).orElse(null);
                if (player.getUniqueId().equals(owner) || player.hasPermission("codframe.admin")) {
                    clearProtection(frame);
                    player.sendMessage(message("messages.frame.success-remove"));
                } else if (owner == null) {
                    player.sendMessage(message("messages.frame.owner-unresolved"));
                } else {
                    player.sendMessage(ownerMessage("messages.frame.failed-other-protected", frame, owner));
                }
            }
        }, null);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player) {
            player.getScheduler().run(this, task -> {
                Entity target = player.getTargetEntity(4);
                if (target instanceof ItemFrame frame) {
                    playerDoProtection(player, frame);
                } else {
                    player.sendMessage(message("messages.frame.failed-invalid"));
                }
            }, null);
            return true;
        }
        return false;
    }

    @EventHandler(ignoreCancelled = true)
    public void onFrameDropping(HangingBreakEvent event) {
        if (event.getEntity() instanceof ItemFrame frame) {
            if (isLocked(frame)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFrameDamaging(EntityDamageEvent event) {
        if (event.getEntity() instanceof ItemFrame frame) {
            if (isLocked(frame)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFrameDamaging(EntityDamageByBlockEvent event) {
        if (event.getEntity() instanceof ItemFrame frame) {
            if (isLocked(frame)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFrameDamaging(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof ItemFrame frame) {
            if (isLocked(frame)) {
                event.setCancelled(true);
            }
        }
    }

    /**
     * Fires whenever a chunk's entities are loaded, including chunks that were
     * already resident when the plugin enabled. HammerCore frames are imported here
     * before any player can interact with them, and the event runs on the region
     * thread that owns the entities, so direct entity access is safe on Folia too.
     */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        if (!migrateHammerCore) {
            return;
        }
        for (Entity entity : event.getEntities()) {
            if (entity instanceof ItemFrame frame) {
                resolveProtection(frame);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void interactFrame(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof ItemFrame frame && event.getHand() == EquipmentSlot.HAND) {
            Optional<UUID> uuid = resolveProtection(frame);
            if (event.getPlayer().isSneaking() && event.getPlayer().hasPermission("codframe.use")) {
                event.setCancelled(true);
                playerDoProtection(event.getPlayer(), frame);
            } else if (uuid.isPresent() || hasLockMarker(frame)) {
                event.setCancelled(true);
                event.getPlayer().sendActionBar(uuid.map(owner -> ownerMessage("messages.general.owner-info", frame, owner))
                        .orElseGet(() -> message("messages.frame.owner-unresolved")));
                if (frame.getItem().hasItemMeta()) {
                    openBook(frame, event.getPlayer());
                    sendChatPreview(frame.getItem(), event.getPlayer());
                }
            }
        }
    }

    private void sendChatPreview(ItemStack item, Player player) {
        player.sendMessage(message("messages.general.hover-preview").hoverEvent(item.asHoverEvent()));
    }

    private Component message(String key) {
        return MINI_MESSAGE.deserialize(settings.getString(key, ""));
    }

    private Component ownerMessage(String key, ItemFrame frame, UUID uuid) {
        return MINI_MESSAGE.deserialize(settings.getString(key, "").replace("<0>", "<owner>"),
                Placeholder.unparsed("owner", getPlayerName(frame, uuid)));
    }

    private @NotNull String getPlayerName(ItemFrame frame, UUID uuid) {
        String cached = nameCache.get(uuid);
        if (cached != null) {
            return cached;
        }
        var data = frame.getPersistentDataContainer();
        String stored = data.has(NAME_KEY, PersistentDataType.STRING) ? data.get(NAME_KEY, PersistentDataType.STRING) : null;
        if (stored != null && !stored.isBlank()) {
            nameCache.put(uuid, stored);
            return stored;
        }
        if (lastLoginNames != null && getServer().getPluginManager().isPluginEnabled("LastLoginAPI")) {
            try {
                String name = lastLoginNames.apply(uuid);
                if (name != null && !name.isBlank()) {
                    nameCache.put(uuid, name);
                    return name;
                }
            } catch (RuntimeException | LinkageError exception) {
                if (nameLookupWarning.compareAndSet(false, true)) {
                    getLogger().warning("LastLoginAPI could not look up an owner; using the local player record.");
                }
            }
        }
        asyncBackfillName(uuid);
        return uuid.toString();
    }

    private void asyncBackfillName(UUID uuid) {
        if (nameCache.containsKey(uuid) || !pendingLookups.add(uuid)) {
            return;
        }
        getServer().getAsyncScheduler().runNow(this, task -> {
            try {
                OfflinePlayer offlineOwner = Bukkit.getOfflinePlayer(uuid);
                String name = offlineOwner.getName();
                if (name != null) nameCache.putIfAbsent(uuid, name);
            } finally {
                pendingLookups.remove(uuid);
            }
        });
    }

    private static final class LastLoginNames {
        static Function<UUID, String> lookup() {
            var api = LastLogin.getApi();
            return api == null ? null : uuid -> {
                var player = api.getPlayer(uuid);
                return player == null ? null : player.getName();
            };
        }
    }
}
