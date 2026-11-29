package com.drakescraft.suites.multiverse;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With standalone MultiverseNets installed the suite yields its engine, but its plugin.yml still
 * declares /mvnets. Nothing set an executor, so when the suite owned the label the player only got
 * the usage line. The suite command must run the standalone one.
 */
class StandaloneCommandDelegationTest {

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void withoutStandaloneTheEmbeddedEngineOwnsTheCommand() {
        ServerMock server = MockBukkit.mock();
        MockBukkit.load(DrakesMultiversePlugin.class);

        org.bukkit.command.PluginCommand own = (org.bukkit.command.PluginCommand)
                server.getCommandMap().getCommand("drakesmultiverse:mvnets");
        assertTrue(own.getExecutor() instanceof com.chagui68.multiversenets.command.MvnetsCommand);
        assertTrue(server.dispatchCommand(server.getConsoleSender(), "mvnets help"));
    }

    @Test
    void suiteCommandRunsTheStandaloneCommand() {
        ServerMock server = MockBukkit.mock();
        MockBukkit.createMockPlugin("MultiverseNets");
        AtomicReference<String[]> ran = new AtomicReference<>();
        AtomicReference<String> usedLabel = new AtomicReference<>();
        Command standalone = new Command("mvnets") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                ran.set(args);
                usedLabel.set(label);
                return true;
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                return List.of("info", "devices");
            }
        };
        server.getCommandMap().register("multiversenets", standalone);

        MockBukkit.load(DrakesMultiversePlugin.class);

        assertTrue(server.dispatchCommand(server.getConsoleSender(), "drakesmultiverse:mvnets info"));
        assertArrayEquals(new String[]{"info"}, ran.get());
        assertEquals("mvnets", usedLabel.get());
        assertEquals(List.of("info", "devices"),
                server.getCommandMap().getCommand("drakesmultiverse:mvnets")
                        .tabComplete(server.getConsoleSender(), "mvnets", new String[]{""}));
    }
}
