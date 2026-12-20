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
package com.atlauncher.viewmodel.impl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.atlauncher.data.Instance;
import com.atlauncher.data.InstanceLauncher;
import com.atlauncher.data.minecraft.MinecraftVersion;

import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.subjects.BehaviorSubject;

class EditInstanceViewModelTest {
    private final UUID id = UUID.randomUUID();
    private final BehaviorSubject<List<Instance>> instances = BehaviorSubject.create();

    private Instance create(UUID uuid, String version, boolean vanilla) {
        Instance instance = new Instance(new MinecraftVersion());
        instance.uuid = uuid;
        instance.id = version;
        instance.launcher = new InstanceLauncher();
        instance.launcher.name = "Test";
        instance.launcher.vanillaInstance = vanilla;
        return instance;
    }

    @Test
    void followsIdAcrossReplacementAndDeletionEvenWithIdenticalNames() {
        Instance original = create(id, "1.20", true);
        Instance other = create(UUID.randomUUID(), "1.20", true);
        Instance replacement = create(id, "1.21", true);
        EditInstanceViewModel model = new EditInstanceViewModel(original, instances);
        TestObserver<Optional<Instance>> observer = model.getInstance().test();
        instances.onNext(Arrays.asList(other, original));
        instances.onNext(Arrays.asList(other, replacement));
        instances.onNext(Collections.singletonList(other));
        observer.assertValues(Optional.of(original), Optional.of(replacement), Optional.empty());
        observer.dispose();
        assertFalse(instances.hasObservers());
    }

    @Test
    void loaderChangesRefreshBrowsingWithoutPromptingForMinecraftReinstall() {
        Instance original = create(id, "1.21", true);
        EditInstanceViewModel model = new EditInstanceViewModel(original, instances);
        original.launcher.loaderVersion = new com.atlauncher.data.minecraft.loaders.LoaderVersion("1", false, "Fabric");
        assertTrue(model.needsRebuild(original));
        assertFalse(model.bind(original));
        original.launcher.loaderVersion.version = "2";
        assertTrue(model.needsRebuild(original));
        assertFalse(model.bind(original));
        original.launcher.loaderVersion = null;
        assertTrue(model.needsRebuild(original));
    }

    @Test
    void rebuildsOnRenameAndPromptsOnceOnlyForAVanillaVersionChange() {
        Instance original = create(id, "1.20", true);
        EditInstanceViewModel model = new EditInstanceViewModel(original, instances);
        assertFalse(model.needsRebuild(original));
        original.launcher.name = "Renamed";
        assertTrue(model.needsRebuild(original));
        assertFalse(model.bind(original));
        Instance sameVersion = create(id, "1.20", true);
        assertTrue(model.needsRebuild(sameVersion));
        assertFalse(model.bind(sameVersion));
        Instance updated = create(id, "1.21", true);
        assertTrue(model.bind(updated));
        assertFalse(model.bind(updated));
        assertFalse(model.bind(create(id, "1.22", false)));
        assertFalse(model.bind(create(id, "1.23", false)));
    }
}
