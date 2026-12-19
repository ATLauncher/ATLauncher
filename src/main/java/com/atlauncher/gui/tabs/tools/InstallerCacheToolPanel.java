package com.atlauncher.gui.tabs.tools;

import java.io.IOException;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.builders.HTMLBuilder;
import com.atlauncher.data.minecraft.loaders.ProcessorCache;
import com.atlauncher.managers.LogManager;

public class InstallerCacheToolPanel extends AbstractToolPanel {
    public InstallerCacheToolPanel() {
        super(GetText.tr("Installer Cache"));
        MIDDLE_PANEL.add(new JLabel(new HTMLBuilder().center().split(60).text(GetText.tr(
                "Clear processor records to rebuild generated files on the next install. Instances and downloads are preserved."))
                .build()));
        JCheckBox neoForge = new JCheckBox("NeoForge", true);
        JCheckBox forge = new JCheckBox("Forge", true);
        BOTTOM_PANEL.add(neoForge);
        BOTTOM_PANEL.add(forge);
        BOTTOM_PANEL.add(LAUNCH_BUTTON);
        LAUNCH_BUTTON.setText(GetText.tr("Clear Cache"));
        LAUNCH_BUTTON.addActionListener(e -> {
            if (!forge.isSelected() && !neoForge.isSelected()) {
                JOptionPane.showMessageDialog(this, GetText.tr("Select at least one loader."));
                return;
            }
            try {
                boolean cleared = ProcessorCache.clear(forge.isSelected(), neoForge.isSelected());
                JOptionPane.showMessageDialog(this, cleared ? GetText.tr("Installer cache cleared.")
                        : GetText.tr("An installation is in progress. Try again when it finishes."));
            } catch (IOException | SecurityException ex) {
                LogManager.logStackTrace(ex);
                JOptionPane.showMessageDialog(this, GetText.tr("Could not clear all installer records. Check the console."));
            }
        });
    }
}
