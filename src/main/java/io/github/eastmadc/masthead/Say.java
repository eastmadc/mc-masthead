package io.github.eastmadc.masthead;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Masthead's coloured replies and its version: the Paper-only calls Masthead.java makes. They live here so Masthead.class
 * names no Adventure or Paper type: Spigot checks that class as it loads it, before onLoad can say Masthead needs Paper.
 */
final class Say {
    private Say() { }

    static void gray(CommandSender to, String text) { to.sendMessage(Component.text(text, NamedTextColor.GRAY)); }
    static void green(CommandSender to, String text) { to.sendMessage(Component.text(text, NamedTextColor.GREEN)); }
    static void red(CommandSender to, String text) { to.sendMessage(Component.text(text, NamedTextColor.RED)); }
    static void yellow(CommandSender to, String text) { to.sendMessage(Component.text(text, NamedTextColor.YELLOW)); }
    static void gold(CommandSender to, String text) { to.sendMessage(Component.text(text, NamedTextColor.GOLD)); }
    static void aqua(CommandSender to, String text) { to.sendMessage(Component.text(text, NamedTextColor.AQUA)); }

    static String version(JavaPlugin p) { return p.getPluginMeta().getVersion(); }
}
