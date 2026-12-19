/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2013-2022 ATLauncher
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.atlauncher.gui.dialogs.editinstancedialog;

import java.awt.BorderLayout;
import java.awt.FlowLayout;

import javax.swing.JButton;
import javax.swing.JPanel;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.data.Instance;
import com.atlauncher.data.ModManagement;
import com.atlauncher.gui.tabs.InstanceSettingsTabbedPane;

public class SettingsSection extends SectionPanel {
    private InstanceSettingsTabbedPane tabbedPane;
    private final JButton saveButton = new JButton(GetText.tr("Save"));
    private final JButton resetButton = new JButton(GetText.tr("Reset"));

    public SettingsSection(EditDialog parent, ModManagement serverOrInstance) {
        super(parent, serverOrInstance);
    }

    @Override
    void onSelected() {
        if (tabbedPane != null) {
            return;
        }
        tabbedPane = new InstanceSettingsTabbedPane((Instance) instanceOrServer);
        add(tabbedPane, BorderLayout.CENTER);

        JPanel bottomPanel = new JPanel();
        bottomPanel.setLayout(new FlowLayout());

        saveButton.addActionListener(arg0 -> {
            if (tabbedPane.saveSettings()) {
                App.TOASTER.pop("Instance Settings Saved");
            }
        });

        resetButton.addActionListener(arg0 -> {
            tabbedPane.resetSettings();
        });

        bottomPanel.add(resetButton);
        bottomPanel.add(saveButton);

        add(bottomPanel, BorderLayout.SOUTH);
    }

    @Override
    public void updateUIState() {
        resetButton.setEnabled(!isLaunchingOrLaunched);
        saveButton.setEnabled(!isLaunchingOrLaunched);
    }
}
