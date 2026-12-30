package com.drakescraft.suites.server.compensation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IrpBackupCompensationTest {

    @Test
    void decodesSyntheticIrpBackupPreservingSlimeTinkerMetadata(@TempDir Path tempDir) throws Exception {
        ServerMock server = MockBukkit.mock();
        try {
            JavaPlugin plugin = MockBukkit.createMockPlugin();
            UUID playerId = UUID.randomUUID();

            ItemStack helmet = buildTinkerArmour(
                plugin,
                Material.IRON_HELMET,
                "Reinforced Tinker Helmet",
                "SLIME_TINKER_HELMET",
                "Reinforced Alloy",
                "Carbon Mesh",
                "Steel"
            );
            ItemStack boots = buildTinkerArmour(
                plugin,
                Material.IRON_BOOTS,
                "Reinforced Tinker Boots",
                "SLIME_TINKER_BOOTS",
                "Reinforced Alloy",
                "Carbon Mesh",
                "Reinforced Alloy"
            );
            ItemStack diamond = new ItemStack(Material.DIAMOND, 12);

            long ts = System.currentTimeMillis() - 60_000L;
            writeSyntheticBackup(
                tempDir.resolve("backups"),
                IrpBackupReader.BackupType.WORLD_CHANGE,
                playerId,
                ts,
                "world",
                new ItemStack[]{boots, null, null, helmet},
                new ItemStack[]{diamond, null, new ItemStack(Material.ENDER_PEARL, 4)}
            );

            IrpBackupReader reader = new IrpBackupReader(tempDir.resolve("backups"));
            IrpBackupReader.BackupRef ref = reader.resolveBackup(playerId, "1").orElseThrow();
            IrpBackupReader.LoadedBackup loaded = reader.loadBackup(ref);

            assertEquals(4, loaded.slots().size());
            assertEquals("A0", loaded.slots().get(0).slotId());
            assertEquals("A3", loaded.slots().get(1).slotId());

            String helmetDesc = IrpBackupReader.describeItem(loaded.slots().get(1).item());
            assertTrue(helmetDesc.contains("Reinforced Tinker Helmet"));
            assertTrue(helmetDesc.contains("SLIME_TINKER_HELMET"));
            assertTrue(helmetDesc.contains("Reinforced Alloy/Carbon Mesh/Steel"));

            List<IrpBackupReader.BackupSlot> armourOnly = IrpBackupReader.selectSlots(loaded, "armadura");
            assertEquals(2, armourOnly.size());

            List<IrpBackupReader.BackupSlot> byMaterial = IrpBackupReader.selectSlots(loaded, "material:Reinforced Alloy");
            assertEquals(2, byMaterial.size());
        } finally {
            MockBukkit.unmock();
        }
    }

    @Test
    void commandVerDarDryRunIdempotencyForceCapAndDuplicateWarning(@TempDir Path tempDir) throws Exception {
        ServerMock server = MockBukkit.mock();
        try {
            JavaPlugin plugin = MockBukkit.createMockPlugin();
            Path dataDir = tempDir.resolve("plugin-data");
            Path backupsDir = tempDir.resolve("irp-backups");
            CompensationModule module = new CompensationModule(plugin, dataDir, backupsDir);
            CompensationStore store = new CompensationStore(dataDir);

            PlayerMock player = server.addPlayer("Pasiente");
            UUID playerId = player.getUniqueId();

            ItemStack helmet = buildTinkerArmour(
                plugin,
                Material.IRON_HELMET,
                "Reinforced Tinker Helmet",
                "SLIME_TINKER_HELMET",
                "Reinforced Alloy",
                "Carbon Mesh",
                "Steel"
            );
            ItemStack boots = buildTinkerArmour(
                plugin,
                Material.IRON_BOOTS,
                "Reinforced Tinker Boots",
                "SLIME_TINKER_BOOTS",
                "Reinforced Alloy",
                "Carbon Mesh",
                "Reinforced Alloy"
            );

            // Give player a matching helmet in live inventory to trigger duplicate warning
            player.getInventory().addItem(helmet.clone());

            long ts = System.currentTimeMillis() - 120_000L;
            writeSyntheticBackup(
                backupsDir,
                IrpBackupReader.BackupType.WORLD_CHANGE,
                playerId,
                ts,
                "world",
                new ItemStack[]{boots, null, null, helmet},
                new ItemStack[]{new ItemStack(Material.GOLD_INGOT, 8)}
            );

            ConsoleCommandSenderMock console = server.getConsoleSender();
            Command devCmd = new Command("devolucion") {
                @Override
                public boolean execute(org.bukkit.command.CommandSender sender, String label, String[] args) {
                    return true;
                }
            };

            // 1. Missing player
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "ver", "NoSuchPlayer", "1"});
            assertTrue(lastMessages(console).contains("No se encontró el UUID"));

            // 2. Bad backup id
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "ver", "Pasiente", "99"});
            assertTrue(lastMessages(console).contains("No se encontró respaldo IRP"));

            // 3. Dry-run should not write to store
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "Pasiente", "latest", "A0,A3", "Ticket #760", "--dry-run"});
            String dryOut = lastMessages(console);
            assertTrue(dryOut.contains("[DRY-RUN]"));
            assertTrue(dryOut.contains("Advertencia posible duplicado"));
            assertTrue(store.loadItems(CompensationStore.keyForUuid(playerId)).isEmpty());

            // 4. Actual dar writes to store and audit log
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "Pasiente", "1", "A0,A3", "Ticket", "#760"});
            List<ItemStack> stored = store.loadItems(CompensationStore.keyForUuid(playerId));
            assertEquals(2, stored.size());
            String audit = Files.readString(dataDir.resolve("compensations-audit.log"));
            assertTrue(audit.contains("IRP_ADD"));
            assertTrue(audit.contains("ticket=760"));
            assertTrue(audit.contains("slots=A0,A3"));

            // 5. Idempotency blocks second dar without --force
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "Pasiente", "1", "A0,A3", "Repeat"});
            assertTrue(lastMessages(console).contains("ya fueron devueltos anteriormente"));
            assertEquals(2, store.loadItems(CompensationStore.keyForUuid(playerId)).size());

            // 6. --force bypasses idempotency
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "Pasiente", "1", "A0", "Manual", "override", "--force"});
            assertEquals(3, store.loadItems(CompensationStore.keyForUuid(playerId)).size());
        } finally {
            MockBukkit.unmock();
        }
    }

    @Test
    void rejectsMoreThan54StacksPerCommand(@TempDir Path tempDir) throws Exception {
        ServerMock server = MockBukkit.mock();
        try {
            JavaPlugin plugin = MockBukkit.createMockPlugin();
            Path dataDir = tempDir.resolve("plugin-data");
            Path backupsDir = tempDir.resolve("irp-backups");
            CompensationModule module = new CompensationModule(plugin, dataDir, backupsDir);
            PlayerMock player = server.addPlayer("CapTester");

            ItemStack[] inv = new ItemStack[55];
            for (int i = 0; i < 55; i++) {
                inv[i] = new ItemStack(Material.COBBLESTONE, 1);
            }
            writeSyntheticBackup(
                backupsDir,
                IrpBackupReader.BackupType.FORCE,
                player.getUniqueId(),
                System.currentTimeMillis(),
                "world",
                new ItemStack[0],
                inv
            );

            ConsoleCommandSenderMock console = server.getConsoleSender();
            Command devCmd = new Command("devolucion") {
                @Override
                public boolean execute(org.bukkit.command.CommandSender sender, String label, String[] args) {
                    return true;
                }
            };
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "CapTester", "1", "todo"});
            assertTrue(lastMessages(console).contains("Máximo 54 stacks por comando"));
            assertTrue(new CompensationStore(dataDir).loadItems(CompensationStore.keyForUuid(player.getUniqueId())).isEmpty());
        } finally {
            MockBukkit.unmock();
        }
    }

    @Test
    void jsonOutputSupportsVerDryRunDarIdempotencyAndErrors(@TempDir Path tempDir) throws Exception {
        ServerMock server = MockBukkit.mock();
        try {
            JavaPlugin plugin = MockBukkit.createMockPlugin();
            Path dataDir = tempDir.resolve("plugin-data");
            Path backupsDir = tempDir.resolve("irp-backups");
            CompensationModule module = new CompensationModule(plugin, dataDir, backupsDir);
            CompensationStore store = new CompensationStore(dataDir);

            PlayerMock player = server.addPlayer("Pasiente");
            UUID playerId = player.getUniqueId();

            ItemStack helmet = buildTinkerArmour(
                plugin,
                Material.IRON_HELMET,
                "Reinforced Tinker Helmet",
                "SLIME_TINKER_HELMET",
                "Reinforced Alloy",
                "Carbon Mesh",
                "Steel"
            );
            ItemStack boots = buildTinkerArmour(
                plugin,
                Material.IRON_BOOTS,
                "Reinforced Tinker Boots",
                "SLIME_TINKER_BOOTS",
                "Reinforced Alloy",
                "Carbon Mesh",
                "Reinforced Alloy"
            );
            player.getInventory().addItem(helmet.clone());

            long ts = System.currentTimeMillis() - 90_000L;
            writeSyntheticBackup(
                backupsDir,
                IrpBackupReader.BackupType.WORLD_CHANGE,
                playerId,
                ts,
                "world",
                new ItemStack[]{boots, null, null, helmet},
                new ItemStack[]{new ItemStack(Material.DIAMOND, 4)}
            );

            ConsoleCommandSenderMock console = server.getConsoleSender();
            Command devCmd = new Command("devolucion") {
                @Override
                public boolean execute(org.bukkit.command.CommandSender sender, String label, String[] args) {
                    return true;
                }
            };

            // 1. ver --json
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "ver", "Pasiente", "1", "--json"});
            JsonObject verJson = JsonParser.parseString(lastMessages(console).trim()).getAsJsonObject();
            assertEquals("devolucion-irp.v1", verJson.get("schema").getAsString());
            assertTrue(verJson.get("ok").getAsBoolean());
            assertEquals("ver", verJson.get("action").getAsString());
            assertTrue(verJson.get("online").getAsBoolean());
            JsonArray slots = verJson.getAsJsonArray("slots");
            assertEquals(3, slots.size());
            JsonArray dups = verJson.getAsJsonArray("duplicateWarnings");
            assertEquals(1, dups.size());
            assertEquals("A3", dups.get(0).getAsString());
            JsonObject helmetSlot = slots.get(1).getAsJsonObject();
            assertEquals("SLIME_TINKER_HELMET", helmetSlot.get("slimefunId").getAsString());
            assertEquals("Reinforced Alloy/Carbon Mesh/Steel", helmetSlot.get("tinkerSummary").getAsString());
            assertTrue(helmetSlot.get("potentialDuplicate").getAsBoolean());
            assertFalse(helmetSlot.get("itemHash").getAsString().isBlank());

            // 2. dar --dry-run --json
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "Pasiente", "1", "A0,A3", "Ticket", "#760", "--dry-run", "--json"});
            JsonObject dryJson = JsonParser.parseString(lastMessages(console).trim()).getAsJsonObject();
            assertTrue(dryJson.get("ok").getAsBoolean());
            assertEquals("dar", dryJson.get("action").getAsString());
            assertTrue(dryJson.get("dryRun").getAsBoolean());
            assertEquals(0, dryJson.get("addedCount").getAsInt());
            assertEquals(2, dryJson.getAsJsonArray("slots").size());
            assertEquals("A3", dryJson.getAsJsonArray("duplicateWarnings").get(0).getAsString());
            assertTrue(store.loadItems(CompensationStore.keyForUuid(playerId)).isEmpty());

            // 3. dar --json (real grant)
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "Pasiente", "1", "A0", "Ticket", "#760", "--json"});
            JsonObject darJson = JsonParser.parseString(lastMessages(console).trim()).getAsJsonObject();
            assertTrue(darJson.get("ok").getAsBoolean());
            assertFalse(darJson.get("dryRun").getAsBoolean());
            assertEquals(1, darJson.get("addedCount").getAsInt());
            assertEquals(1, store.loadItems(CompensationStore.keyForUuid(playerId)).size());

            // 4. idempotency failure with --json
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "dar", "Pasiente", "1", "A0", "Repeat", "--json"});
            JsonObject dupClaimJson = JsonParser.parseString(lastMessages(console).trim()).getAsJsonObject();
            assertFalse(dupClaimJson.get("ok").getAsBoolean());
            assertEquals("A0", dupClaimJson.getAsJsonArray("alreadyClaimedSlots").get(0).getAsString());

            // 5. missing player and bad backup id with --json
            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "ver", "GhostPlayer999", "1", "--json"});
            JsonObject missingJson = JsonParser.parseString(lastMessages(console).trim()).getAsJsonObject();
            assertFalse(missingJson.get("ok").getAsBoolean());
            assertTrue(missingJson.get("error").getAsString().contains("No se encontró el UUID"));

            module.onCommand(console, devCmd, "devolucion", new String[]{"irp", "ver", "Pasiente", "999", "--json"});
            JsonObject badIdJson = JsonParser.parseString(lastMessages(console).trim()).getAsJsonObject();
            assertFalse(badIdJson.get("ok").getAsBoolean());
            assertTrue(badIdJson.get("error").getAsString().contains("No se encontró respaldo IRP"));
        } finally {
            MockBukkit.unmock();
        }
    }

    @Test
    void reclamarRejectsNonSurvivalGameMode(@TempDir Path tempDir) throws Exception {
        ServerMock server = MockBukkit.mock();
        try {
            JavaPlugin plugin = MockBukkit.createMockPlugin();
            Path dataDir = tempDir.resolve("drakes-server");
            Path backupsDir = tempDir.resolve("irp-backups");
            CompensationStore store = new CompensationStore(dataDir);
            CompensationModule module = new CompensationModule(plugin, dataDir, backupsDir);

            PlayerMock player = server.addPlayer("ModeCheckPlayer");
            store.addItems(
                CompensationStore.keyForUuid(player.getUniqueId()),
                "ModeCheckPlayer",
                "CONSOLE",
                "Ticket #761",
                List.of(new ItemStack(Material.DIAMOND, 2))
            );

            Command claimCmd = new Command("reclamar") {
                @Override
                public boolean execute(org.bukkit.command.CommandSender sender, String label, String[] args) {
                    return true;
                }
            };

            player.setGameMode(GameMode.CREATIVE);
            assertTrue(module.onCommand(player, claimCmd, "reclamar", new String[0]));
            assertTrue(player.getOpenInventory().getTopInventory() == null || !(player.getOpenInventory().getTopInventory().getHolder() instanceof CompensationChestHolder));

            player.setGameMode(GameMode.SURVIVAL);
            assertTrue(module.onCommand(player, claimCmd, "reclamar", new String[0]));
            assertTrue(player.getOpenInventory().getTopInventory().getHolder() instanceof CompensationChestHolder);
        } finally {
            MockBukkit.unmock();
        }
    }

    private static ItemStack buildTinkerArmour(
        JavaPlugin plugin,
        Material material,
        String displayName,
        String slimefunId,
        String plate,
        String gambeson,
        String links
    ) {
        ItemStack stack = new ItemStack(material, 1);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(displayName));
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "slimefun_item"), PersistentDataType.STRING, slimefunId);
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "st_material_plate"), PersistentDataType.STRING, plate);
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "st_material_gambeson"), PersistentDataType.STRING, gambeson);
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "st_material_links"), PersistentDataType.STRING, links);
        stack.setItemMeta(meta);
        return stack;
    }

    private static void writeSyntheticBackup(
        Path backupsRoot,
        IrpBackupReader.BackupType type,
        UUID playerUuid,
        long timestamp,
        String world,
        ItemStack[] armour,
        ItemStack[] inventory
    ) throws Exception {
        Path dir = backupsRoot.resolve(type.getFolderName()).resolve(playerUuid.toString());
        Files.createDirectories(dir);
        Path file = dir.resolve(timestamp + ".yml");

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("armour", IrpBackupReader.encodeVersion3(armour));
        yaml.set("inventory", IrpBackupReader.encodeVersion3(inventory));
        yaml.set("location.world", world);
        yaml.set("logType", type.name());
        yaml.set("version", "v1_21_R7");
        yaml.save(file.toFile());
    }

    private static String lastMessages(ConsoleCommandSenderMock console) {
        StringBuilder sb = new StringBuilder();
        String msg;
        while ((msg = console.nextMessage()) != null) {
            sb.append(msg).append('\n');
        }
        return sb.toString();
    }
}
