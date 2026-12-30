package com.drakescraft.suites.server.compensation;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Read-only reader and decoder for InventoryRollbackPlus (IRP) YAML backup files.
 * Decodes IRP_VERSION:2 and IRP_VERSION:3 payloads directly from disk without requiring
 * a compile-time or runtime dependency on the IRP plugin.
 */
public final class IrpBackupReader {

    private static final String MODERN_PREFIX = "IRP_VERSION:";
    private static final int MAX_DESERIALIZED_SLOTS = 512;
    private static final Pattern RELATIVE_TIME_PATTERN = Pattern.compile("^(\\d+)([mhd])$", Pattern.CASE_INSENSITIVE);
    private static final Pattern RANGE_PATTERN = Pattern.compile("^([aA]?)(\\d+)-([aA]?)(\\d+)$");
    private static final DateTimeFormatter UTC_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'")
        .withZone(ZoneOffset.UTC);

    public enum BackupType {
        DEATH("deaths"),
        QUIT("quits"),
        JOIN("joins"),
        WORLD_CHANGE("worldChanges"),
        FORCE("force");

        private final String folderName;

        BackupType(String folderName) {
            this.folderName = folderName;
        }

        public String getFolderName() {
            return folderName;
        }
    }

    public record BackupRef(
        @Nonnull UUID playerUuid,
        @Nonnull BackupType type,
        long timestamp,
        @Nonnull String world,
        @Nonnull String deathReason,
        @Nonnull Path file
    ) {
        @Nonnull
        public String backupId() {
            return type.name() + ":" + timestamp;
        }

        @Nonnull
        public String formattedUtc() {
            return UTC_FORMAT.format(Instant.ofEpochMilli(timestamp));
        }
    }

    public record BackupSlot(
        @Nonnull String slotId,
        boolean armour,
        int index,
        @Nonnull ItemStack item,
        @Nonnull String itemHash
    ) {
    }

    public record LoadedBackup(
        @Nonnull BackupRef ref,
        @Nonnull List<BackupSlot> slots
    ) {
    }

    private final Path backupsRoot;

    public IrpBackupReader(@Nonnull Path backupsRoot) {
        this.backupsRoot = backupsRoot;
    }

    /**
     * Lists all YAML backups for a player UUID, sorted newest-first.
     */
    @Nonnull
    public List<BackupRef> listBackups(@Nonnull UUID playerUuid) {
        List<BackupRef> refs = new ArrayList<>();
        for (BackupType type : BackupType.values()) {
            Path playerDir = backupsRoot.resolve(type.getFolderName()).resolve(playerUuid.toString());
            if (!Files.isDirectory(playerDir)) {
                continue;
            }
            try (var stream = Files.list(playerDir)) {
                stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".yml"))
                    .forEach(file -> {
                        String name = file.getFileName().toString();
                        String tsPart = name.substring(0, name.length() - 4);
                        long ts;
                        try {
                            ts = Long.parseLong(tsPart);
                        } catch (NumberFormatException ignored) {
                            return;
                        }
                        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
                        String world = yaml.getString("location.world", "unknown");
                        String deathReason = yaml.getString("deathReason", "");
                        refs.add(new BackupRef(playerUuid, type, ts, world, deathReason == null ? "" : deathReason, file));
                    });
            } catch (IOException ignored) {
                // Skip unreadable backup directory
            }
        }
        refs.sort(Comparator.comparingLong(BackupRef::timestamp).reversed());
        return refs;
    }

    /**
     * Resolves a backup selector: "latest", 1-based index ("1"), relative time ("15m", "2h", "1d"),
     * epoch milliseconds, or canonical "<TYPE>:<timestamp>".
     */
    @Nonnull
    public Optional<BackupRef> resolveBackup(@Nonnull UUID playerUuid, @Nonnull String selector) {
        List<BackupRef> backups = listBackups(playerUuid);
        if (backups.isEmpty()) {
            return Optional.empty();
        }
        String trimmed = selector.trim();
        if (trimmed.equalsIgnoreCase("latest")) {
            return Optional.of(backups.get(0));
        }

        if (trimmed.contains(":")) {
            for (BackupRef ref : backups) {
                if (ref.backupId().equalsIgnoreCase(trimmed)) {
                    return Optional.of(ref);
                }
            }
            return Optional.empty();
        }

        Matcher relMatcher = RELATIVE_TIME_PATTERN.matcher(trimmed);
        if (relMatcher.matches()) {
            long value = Long.parseLong(relMatcher.group(1));
            String unit = relMatcher.group(2).toLowerCase(Locale.ROOT);
            long millis = switch (unit) {
                case "m" -> value * 60_000L;
                case "h" -> value * 3_600_000L;
                case "d" -> value * 86_400_000L;
                default -> 0L;
            };
            long targetTs = System.currentTimeMillis() - millis;
            BackupRef closest = null;
            long bestDiff = Long.MAX_VALUE;
            for (BackupRef ref : backups) {
                long diff = Math.abs(ref.timestamp() - targetTs);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    closest = ref;
                }
            }
            return Optional.ofNullable(closest);
        }

        try {
            long num = Long.parseLong(trimmed);
            if (num >= 1 && num <= backups.size()) {
                return Optional.of(backups.get((int) num - 1));
            }
            for (BackupRef ref : backups) {
                if (ref.timestamp() == num) {
                    return Optional.of(ref);
                }
            }
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /**
     * Loads and decodes armour and main inventory stacks from a backup YAML file.
     */
    @Nonnull
    public LoadedBackup loadBackup(@Nonnull BackupRef ref) throws IOException {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(ref.file().toFile());
        List<BackupSlot> slots = new ArrayList<>();

        ItemStack[] armour = decodeItemStacks(yaml.getString("armour"));
        for (int i = 0; i < armour.length; i++) {
            ItemStack item = armour[i];
            if (isNonEmpty(item)) {
                slots.add(new BackupSlot("A" + i, true, i, item, hashItem(item)));
            }
        }

        ItemStack[] inventory = decodeItemStacks(yaml.getString("inventory"));
        for (int i = 0; i < inventory.length; i++) {
            ItemStack item = inventory[i];
            if (isNonEmpty(item)) {
                slots.add(new BackupSlot(String.valueOf(i), false, i, item, hashItem(item)));
            }
        }

        return new LoadedBackup(ref, slots);
    }

    /**
     * Selects stacks from a loaded backup using "armadura", "todo", "material:<X>",
     * or comma-separated slot specs (e.g. "A0,A3" or "0,5-8").
     */
    @Nonnull
    public static List<BackupSlot> selectSlots(@Nonnull LoadedBackup backup, @Nonnull String selector) {
        String trimmed = selector.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("El selector de slots no puede estar vacío.");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.equals("armadura") || lower.equals("armour") || lower.equals("armor")) {
            return backup.slots().stream().filter(BackupSlot::armour).toList();
        }
        if (lower.equals("todo") || lower.equals("all")) {
            return new ArrayList<>(backup.slots());
        }
        if (lower.startsWith("material:")) {
            String query = trimmed.substring("material:".length()).trim().toLowerCase(Locale.ROOT);
            if (query.isEmpty()) {
                throw new IllegalArgumentException("Debes indicar un texto después de 'material:'.");
            }
            return backup.slots().stream()
                .filter(slot -> matchesMaterialQuery(slot.item(), query))
                .toList();
        }

        Map<String, BackupSlot> byId = new LinkedHashMap<>();
        for (BackupSlot slot : backup.slots()) {
            byId.put(slot.slotId().toUpperCase(Locale.ROOT), slot);
        }

        List<String> requestedIds = new ArrayList<>();
        for (String token : trimmed.split(",")) {
            String part = token.trim().toUpperCase(Locale.ROOT);
            if (part.isEmpty()) {
                continue;
            }
            Matcher range = RANGE_PATTERN.matcher(part);
            if (range.matches()) {
                String prefixStart = range.group(1);
                int start = Integer.parseInt(range.group(2));
                String prefixEnd = range.group(3);
                int end = Integer.parseInt(range.group(4));
                if (!prefixStart.equals(prefixEnd) || start > end || (end - start) > 100) {
                    throw new IllegalArgumentException("Rango de slots inválido: '" + part + "'.");
                }
                for (int idx = start; idx <= end; idx++) {
                    requestedIds.add(prefixStart + idx);
                }
            } else {
                requestedIds.add(part);
            }
        }

        if (requestedIds.isEmpty()) {
            throw new IllegalArgumentException("No se especificaron slots válidos.");
        }

        List<BackupSlot> selected = new ArrayList<>();
        for (String id : requestedIds) {
            BackupSlot found = byId.get(id);
            if (found == null) {
                throw new IllegalArgumentException("El slot '" + id + "' no existe o está vacío en este respaldo.");
            }
            if (!selected.contains(found)) {
                selected.add(found);
            }
        }
        return selected;
    }

    /**
     * Decodes IRP_VERSION:2 and IRP_VERSION:3 Base64 payloads into an ItemStack array.
     */
    @Nonnull
    public static ItemStack[] decodeItemStacks(@Nullable String rawData) throws IOException {
        if (rawData == null || rawData.isBlank()) {
            return new ItemStack[0];
        }
        byte[] outerBytes;
        try {
            outerBytes = Base64.getDecoder().decode(rawData.trim());
        } catch (IllegalArgumentException ex) {
            throw new IOException("Base64 inválido en respaldo IRP.", ex);
        }
        String decoded = new String(outerBytes, StandardCharsets.UTF_8);
        if (!decoded.startsWith(MODERN_PREFIX)) {
            throw new IOException("Formato de serialización IRP no soportado (se esperaba " + MODERN_PREFIX + ").");
        }
        int firstColon = MODERN_PREFIX.length();
        int secondColon = decoded.indexOf(':', firstColon);
        if (secondColon <= firstColon) {
            throw new IOException("Cabecera IRP_VERSION malformada.");
        }
        String version = decoded.substring(firstColon, secondColon);
        String payload = decoded.substring(secondColon + 1);
        byte[] payloadBytes;
        try {
            payloadBytes = Base64.getDecoder().decode(payload);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Payload Base64 inválido en respaldo IRP v" + version + ".", ex);
        }

        return switch (version) {
            case "2" -> {
                try (ByteArrayInputStream bais = new ByteArrayInputStream(payloadBytes)) {
                    yield readVersion2Stream(bais);
                }
            }
            case "3" -> {
                try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(payloadBytes))) {
                    yield readVersion2Stream(gis);
                }
            }
            default -> throw new IOException("Versión de serialización IRP no soportada: " + version);
        };
    }

    /**
     * Encodes an ItemStack array into IRP_VERSION:3 format (used by tests and fixtures).
     */
    @Nonnull
    static String encodeVersion3(@Nonnull ItemStack[] items) throws IOException {
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        writeLittleEndianInt(rawOut, items.length);
        for (ItemStack item : items) {
            if (item == null) {
                writeLittleEndianInt(rawOut, 0);
                continue;
            }
            ByteArrayOutputStream itemOut = new ByteArrayOutputStream();
            try (BukkitObjectOutputStream boos = new BukkitObjectOutputStream(itemOut)) {
                boos.writeObject(item);
            }
            byte[] serialized = itemOut.toByteArray();
            writeLittleEndianInt(rawOut, serialized.length);
            rawOut.write(serialized);
        }
        ByteArrayOutputStream gzOut = new ByteArrayOutputStream();
        try (GZIPOutputStream gos = new GZIPOutputStream(gzOut)) {
            gos.write(rawOut.toByteArray());
        }
        String inner = Base64.getEncoder().encodeToString(gzOut.toByteArray());
        String full = MODERN_PREFIX + "3:" + inner;
        return Base64.getEncoder().encodeToString(full.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Formats a concise staff-facing summary of an ItemStack, including Slimefun ID
     * and SlimeTinker armour/tool material parts when present.
     */
    @Nonnull
    public static String describeItem(@Nonnull ItemStack item) {
        String name = extractDisplayName(item);
        String sfId = extractPdcString(item, "slimefun_item");
        String tinker = extractTinkerSummary(item);
        StringBuilder sb = new StringBuilder();
        sb.append(name).append(" x").append(item.getAmount());
        if (sfId != null) {
            sb.append(" [").append(sfId).append("]");
        }
        if (tinker != null) {
            sb.append(" [ST: ").append(tinker).append("]");
        }
        return sb.toString();
    }

    /**
     * Computes a deterministic short SHA-256 hash of the serialized ItemStack bytes.
     */
    @Nonnull
    public static String hashItem(@Nonnull ItemStack item) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (BukkitObjectOutputStream boos = new BukkitObjectOutputStream(baos)) {
                boos.writeObject(item);
            }
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(baos.toByteArray());
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (IOException | NoSuchAlgorithmException ex) {
            return Integer.toHexString(item.hashCode());
        }
    }

    /**
     * Checks whether a live inventory already contains a stack that matches the target
     * by Slimefun ID + item data (isSimilar) or SlimeTinker parts.
     */
    public static boolean hasPotentialDuplicate(@Nonnull ItemStack[] liveContents, @Nonnull ItemStack candidate) {
        String candidateSf = extractPdcString(candidate, "slimefun_item");
        String candidateTinker = extractTinkerSummary(candidate);
        for (ItemStack existing : liveContents) {
            if (!isNonEmpty(existing)) {
                continue;
            }
            if (candidate.isSimilar(existing)) {
                return true;
            }
            if (candidateSf != null) {
                String existingSf = extractPdcString(existing, "slimefun_item");
                if (candidateSf.equals(existingSf)) {
                    if (candidateTinker == null || candidateTinker.equals(extractTinkerSummary(existing))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean matchesMaterialQuery(@Nonnull ItemStack item, @Nonnull String lowerQuery) {
        if (item.getType().name().toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        if (extractDisplayName(item).toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        String sfId = extractPdcString(item, "slimefun_item");
        if (sfId != null && sfId.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        String tinker = extractTinkerSummary(item);
        return tinker != null && tinker.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    @Nonnull
    public static String extractDisplayName(@Nonnull ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            Component comp = meta.displayName();
            if (comp != null) {
                String plain = PlainTextComponentSerializer.plainText().serialize(comp).trim();
                if (!plain.isEmpty()) {
                    return plain;
                }
            }
        }
        return item.getType().name();
    }

    @Nullable
    public static String extractSlimefunId(@Nonnull ItemStack item) {
        return extractPdcString(item, "slimefun_item");
    }

    @Nullable
    public static String extractTinkerSummary(@Nonnull ItemStack item) {
        String plate = extractPdcString(item, "st_material_plate");
        String gambeson = extractPdcString(item, "st_material_gambeson");
        String links = extractPdcString(item, "st_material_links");
        if (plate != null || gambeson != null || links != null) {
            return joinParts(plate, gambeson, links);
        }
        String head = extractPdcString(item, "st_material_head");
        String binder = extractPdcString(item, "st_material_binder");
        String rod = extractPdcString(item, "st_material_rod");
        if (head != null || binder != null || rod != null) {
            return joinParts(head, binder, rod);
        }
        return null;
    }

    @Nonnull
    private static String joinParts(@Nullable String a, @Nullable String b, @Nullable String c) {
        return (a != null ? a : "?") + "/" + (b != null ? b : "?") + "/" + (c != null ? c : "?");
    }

    @Nullable
    private static String extractPdcString(@Nonnull ItemStack item, @Nonnull String keyName) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return null;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        for (NamespacedKey key : pdc.getKeys()) {
            if (key.getKey().equalsIgnoreCase(keyName)) {
                return pdc.get(key, PersistentDataType.STRING);
            }
        }
        return null;
    }

    private static ItemStack[] readVersion2Stream(@Nonnull InputStream in) throws IOException {
        int count = readLittleEndianInt(in);
        if (count < 0 || count > MAX_DESERIALIZED_SLOTS) {
            throw new IOException("Cantidad de slots IRP fuera de rango: " + count);
        }
        ItemStack[] items = new ItemStack[count];
        for (int i = 0; i < count; i++) {
            int len = readLittleEndianInt(in);
            if (len < 0) {
                throw new IOException("Longitud negativa en slot IRP " + i);
            }
            if (len == 0) {
                items[i] = null;
                continue;
            }
            byte[] bytes = in.readNBytes(len);
            if (bytes.length != len) {
                throw new IOException("EOF inesperado leyendo slot IRP " + i);
            }
            try (BukkitObjectInputStream bois = new BukkitObjectInputStream(new ByteArrayInputStream(bytes))) {
                items[i] = (ItemStack) bois.readObject();
            } catch (ClassNotFoundException ex) {
                throw new IOException("Clase desconocida deserializando slot IRP " + i, ex);
            }
        }
        return items;
    }

    private static int readLittleEndianInt(@Nonnull InputStream in) throws IOException {
        int b0 = in.read();
        int b1 = in.read();
        int b2 = in.read();
        int b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) {
            throw new IOException("EOF inesperado leyendo entero IRP.");
        }
        return (b0 & 0xFF) | ((b1 & 0xFF) << 8) | ((b2 & 0xFF) << 16) | ((b3 & 0xFF) << 24);
    }

    private static void writeLittleEndianInt(@Nonnull ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
        out.write((value >> 16) & 0xFF);
        out.write((value >> 24) & 0xFF);
    }

    private static boolean isNonEmpty(@Nullable ItemStack item) {
        return item != null && !item.getType().isAir() && item.getAmount() > 0;
    }
}
