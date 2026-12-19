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
import java.awt.Window;

import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

import com.atlauncher.data.ModManagement;

public abstract class SectionPanel extends JPanel {
    protected final Window parent;
    protected final ModManagement instanceOrServer;
    protected boolean isLaunchingOrLaunched = false;

    public SectionPanel(Window parent, ModManagement instanceOrServer) {
        super();

        this.instanceOrServer = instanceOrServer;
        this.parent = parent;

        setBorder(new EmptyBorder(5, 5, 5, 5));
        setLayout(new BorderLayout());
    }

    final void setGameActive(boolean active) {
        isLaunchingOrLaunched = active;
        updateUIState();
    }

    // Called when this tab becomes active, including direct entry from the instance card.
    void onSelected() {
    }

    public abstract void updateUIState();
}
