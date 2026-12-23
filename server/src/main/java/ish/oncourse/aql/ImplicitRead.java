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

package ish.oncourse.aql;

import java.util.Objects;

/**
 * Data an AQL query reads that the paths of its compiled Cayenne expression may not show: a tag, a custom field or
 * a synthetic attribute of an entity. They are resolved while compiling, some of them into a list of ids, so the
 * compiled expression no longer tells which entity they belong to.
 */
public final class ImplicitRead {

    public enum Kind {
        TAG,
        CUSTOM_FIELD,
        SYNTHETIC_ATTRIBUTE
    }

    private final Kind kind;
    private final String entity;
    private final String attribute;

    /**
     * @param entity name of the entity the tag, custom field or synthetic attribute belongs to, e.g. Contact
     * @param attribute name of the custom field or synthetic attribute, or null for a tag
     */
    public ImplicitRead(Kind kind, String entity, String attribute) {
        this.kind = Objects.requireNonNull(kind);
        this.entity = Objects.requireNonNull(entity);
        this.attribute = attribute;
    }

    public Kind getKind() {
        return kind;
    }

    public String getEntity() {
        return entity;
    }

    public String getAttribute() {
        return attribute;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ImplicitRead)) {
            return false;
        }
        ImplicitRead that = (ImplicitRead) o;
        return kind == that.kind && entity.equals(that.entity) && Objects.equals(attribute, that.attribute);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, entity, attribute);
    }

    @Override
    public String toString() {
        return kind + " " + entity + (attribute == null ? "" : "." + attribute);
    }
}
