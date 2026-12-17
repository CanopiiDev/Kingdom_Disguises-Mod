package dev.canopii.kdisguises.gui;

import dev.canopii.kdisguises.KDisguisesPlugin;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Yes/no confirmation for destructive actions.
 */
public final class ConfirmMenu extends Menu {

    private final Component question;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    public ConfirmMenu(KDisguisesPlugin plugin, Player viewer, Component question, Runnable onConfirm, Runnable onCancel) {
        super(plugin, viewer);
        this.question = question;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
    }

    @Override
    protected Component title() {
        return plugin.messages().component("gui.confirm.title");
    }

    @Override
    protected void draw() {
        set(13, Items.named(Material.PAPER, question, List.of()));
        set(29, Items.named(Material.LIME_CONCRETE, plugin.messages().component("gui.confirm.yes"), List.of()),
                click -> onConfirm.run());
        set(33, Items.named(Material.RED_CONCRETE, plugin.messages().component("gui.confirm.no"), List.of()),
                click -> onCancel.run());
    }
}
