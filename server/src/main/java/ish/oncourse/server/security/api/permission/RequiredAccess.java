/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.security.api.permission;

import ish.common.types.KeyCode;

import java.util.Objects;

/**
 * The access key and the rights in it (a {@link ish.common.types.Mask}) that the main permission of an API path checks.
 */
public final class RequiredAccess {

    private final KeyCode keyCode;
    private final int mask;

    public RequiredAccess(KeyCode keyCode, int mask) {
        this.keyCode = Objects.requireNonNull(keyCode);
        this.mask = mask;
    }

    public KeyCode getKeyCode() {
        return keyCode;
    }

    public int getMask() {
        return mask;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RequiredAccess)) {
            return false;
        }
        RequiredAccess that = (RequiredAccess) o;
        return mask == that.mask && keyCode == that.keyCode;
    }

    @Override
    public int hashCode() {
        return Objects.hash(keyCode, mask);
    }

    @Override
    public String toString() {
        return "RequiredAccess{" + keyCode + ", mask " + mask + "}";
    }
}
