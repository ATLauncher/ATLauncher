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
package ui;

import java.awt.Dialog;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

import org.assertj.swing.core.GenericTypeMatcher;
import org.assertj.swing.core.matcher.JButtonMatcher;
import org.assertj.swing.data.Index;
import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.finder.WindowFinder;
import org.assertj.swing.fixture.DialogFixture;
import org.assertj.swing.fixture.FrameFixture;
import org.assertj.swing.fixture.JButtonFixture;
import org.assertj.swing.fixture.JComboBoxFixture;
import org.assertj.swing.fixture.JPanelFixture;
import org.assertj.swing.fixture.JTabbedPaneFixture;
import org.assertj.swing.timing.Condition;
import org.assertj.swing.timing.Pause;
import org.assertj.swing.timing.Timeout;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.atlauncher.gui.card.InstanceCard;
import com.atlauncher.gui.dialogs.editinstancedialog.EditDialog;

import ui.mocks.MockHelper;

public class BasicLauncherUiTest extends AbstractUiTest {
    private void selectTab(JTabbedPaneFixture tabs, String title) {
        // The console can cover the launcher during startup, intercepting native mouse clicks.
        int selected = GuiActionRunner.execute(() -> {
            int index = tabs.target().indexOfTab(title);
            if (index < 0) {
                throw new AssertionError("Missing tab " + title);
            }
            tabs.target().setSelectedIndex(index);
            return index;
        });
        robot().waitForIdle();
        tabs.requireSelectedTab(Index.atIndex(selected));
    }

    @Test
    @Tag("ui")
    public void testTheLauncherOpens() {
        this.frame.button("checkForUpdates").requireVisible();

        JTabbedPaneFixture mainTabsFixture = this.frame.tabbedPane("mainTabs");
        mainTabsFixture.requireVisible();
        mainTabsFixture.requireTitle("News", Index.atIndex(0));
        mainTabsFixture.requireSelectedTab(Index.atIndex(0));

        selectTab(mainTabsFixture, "Accounts");

        JComboBoxFixture accountsTabAccountsComboBox = this.frame.comboBox("accountsTabAccountsComboBox");
        accountsTabAccountsComboBox.requireVisible();
        accountsTabAccountsComboBox.requireItemCount(2);
        accountsTabAccountsComboBox.requireSelection(0);

        // account selector now showing
        JComboBoxFixture accountSelector = this.frame.comboBox("accountSelector");
        accountSelector.requireVisible();
        selectTab(mainTabsFixture, "Create Pack");

        MockHelper.mockJson(mockServer, "GET", "download.nodecdn.net",
                "/containers/atl/meta/minecraft/v1/packages/99586066f9142b08f3f2e705ec306cae2ab860f5/1.16.4.json",
                "1.16.4.json");
        MockHelper.mockJson(mockServer, "GET", "launchermeta.mojang.com",
                "/v1/packages/f8e11ca03b475dd655755b945334c7a0ac2c3b43/1.16.json", "1.16.json");
        MockHelper.mockPng(mockServer, "GET", "resources.download.minecraft.net",
                "/1b/1b5fa6ad7c204f60654d43fa25560ff36a6420dc", "1b5fa6ad7c204f60654d43fa25560ff36a6420dc");
        MockHelper.mockPng(mockServer, "GET", "resources.download.minecraft.net",
                "/a8/a81ca0f94145275865aca5b27df09b17836bc102", "a81ca0f94145275865aca5b27df09b17836bc102");
        MockHelper.mockJar(mockServer, "GET", "libraries.minecraft.net", "/com/atlauncher/test/1.0/test-1.0.jar",
                "test-1.0.jar");
        MockHelper.mockXml(mockServer, "GET", "launcher.mojang.com",
                "/v1/objects/9150e6e5de6d49a83113ed3be5719aed2a387523/client-1.12.xml", "client-1.12.xml");
        MockHelper.mockJar(mockServer, "GET", "launcher.mojang.com",
                "/v1/objects/4addb91039ae452c5612f288bfe6ce925dac92c5/client.jar", "client-1-16-4.jar");

        JPanelFixture createPackPanel = this.frame.panel("createPackPanel");
        createPackPanel.requireVisible();

        JButtonFixture createInstanceButton = createPackPanel.button(JButtonMatcher.withText("Create Instance"));
        createInstanceButton.requireVisible().requireEnabled();
        SwingUtilities.invokeLater(createInstanceButton.target()::doClick);

        Pause.pause(new Condition("Waits for install to finish") {
            @Override
            public boolean test() {
                return Files.exists(workingDir.resolve("instances/Minecraft1164/instance.json"));
            }
        }, Timeout.timeout(30, TimeUnit.SECONDS));

        DialogFixture installSuccessDialog = WindowFinder.findDialog(new GenericTypeMatcher<Dialog>(Dialog.class) {
            @Override
            protected boolean isMatching(Dialog dialog) {
                return dialog.getTitle().matches("Minecraft [0-9\\.]+ Installed");
            }
        }).using(robot());
        installSuccessDialog.requireVisible();
        JButtonFixture ok = installSuccessDialog.button(JButtonMatcher.withText("Ok"));
        ok.requireVisible().requireEnabled();
        GuiActionRunner.execute(() -> ok.target().doClick());

        selectTab(mainTabsFixture, "Instances");

        JPanelFixture instancesPanel = this.frame.panel("instancesPanel");
        instancesPanel.requireVisible();

        GenericTypeMatcher<InstanceCard> installedCard = new GenericTypeMatcher<InstanceCard>(InstanceCard.class) {
            @Override
            protected boolean isMatching(InstanceCard card) {
                return card.isShowing() && "Minecraft 1.16.4".equals(card.getInstance().launcher.name);
            }
        };
        // The Instances tab renders its cards asynchronously after the install dialog closes.
        Pause.pause(new Condition("Waits for the installed instance card") {
            @Override
            public boolean test() {
                return !robot().finder().findAll(instancesPanel.target(), installedCard).isEmpty();
            }
        }, Timeout.timeout(15, TimeUnit.SECONDS));
        JPanelFixture vanillaInstanceCard = instancesPanel.panel(installedCard);
        vanillaInstanceCard.requireVisible();

        vanillaInstanceCard.button(JButtonMatcher.withText("Play")).requireVisible().requireEnabled();
        JButtonFixture edit = vanillaInstanceCard.button(JButtonMatcher.withText("Edit"));
        edit.requireVisible().requireEnabled();
        GuiActionRunner.execute(() -> edit.target().doClick());
        FrameFixture editor = WindowFinder.findFrame(EditDialog.class).using(robot());
        editor.requireVisible();
        editor.button(JButtonMatcher.withText("Manage Data Packs")).requireVisible().requireEnabled();
        editor.button(JButtonMatcher.withText("Change Minecraft Version")).requireVisible().requireEnabled();
        GuiActionRunner.execute(() -> editor.target().dispose());
    }
}
