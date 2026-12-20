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

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.atlauncher.data.Instance;
import com.atlauncher.managers.InstanceManager;

import io.reactivex.rxjava3.core.Observable;

/** Follow the installation, even when the installer replaces its Instance object. */
public final class EditInstanceViewModel {
    private final UUID id;
    private final Observable<Optional<Instance>> current;
    private Instance displayed;
    private String name;
    private Path root;
    private String version;
    private boolean vanilla;
    private String loaderType;
    private String loaderVersion;

    public EditInstanceViewModel(Instance instance) {
        this(instance, InstanceManager.getInstancesObservable());
    }

    EditInstanceViewModel(Instance instance, Observable<List<Instance>> instances) {
        id = instance.getUUID();
        bind(instance);
        current = instances.map(this::find).replay(1).refCount();
    }

    private Optional<Instance> find(List<Instance> instances) {
        return instances.stream().filter(item -> id.equals(item.uuid)).findFirst();
    }

    public Instance latest() {
        return find(InstanceManager.getInstances()).orElse(null);
    }

    public boolean needsRebuild(Instance next) {
        return displayed != next || !Objects.equals(name, next.getName()) || !Objects.equals(root, next.getRoot())
            || !Objects.equals(version, next.id)
            || !Objects.equals(loaderType, next.getLoaderVersion() == null ? null : next.getLoaderVersion().type)
            || !Objects.equals(loaderVersion, next.getLoaderVersion() == null ? null : next.getLoaderVersion().version);
    }

    // Capture values separately because a rename mutates the existing instance.
    public boolean bind(Instance next) {
        boolean changed = vanilla && next.isVanillaInstance() && !Objects.equals(version, next.id);
        displayed = next;
        name = next.getName();
        root = next.getRoot();
        version = next.id;
        loaderType = next.getLoaderVersion() == null ? null : next.getLoaderVersion().type;
        loaderVersion = next.getLoaderVersion() == null ? null : next.getLoaderVersion().version;
        vanilla = next.isVanillaInstance();
        return changed;
    }

    public Observable<Optional<Instance>> getInstance() {
        // A rename publishes the same object. Do not deduplicate these notifications.
        return current;
    }

    public Observable<Boolean> getHasUpdate() {
        return current.distinctUntilChanged().switchMap(value -> value.map(InstancesTabViewModel::getHasUpdateObservable)
            .orElseGet(() -> Observable.just(false))).distinctUntilChanged();
    }
}
