/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.buildcache;

import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

/**
 * A named partition of the cache for one project checksum. A build restores from the first of
 * its input zones holding a full hit, or else a partial one, then saves its result into its output zone unless
 * that zone already holds it, so several final states (e.g. one per CI test group) can coexist under the same checksum.
 *
 * @author Réda Housni Alaoui
 */
public class Zone {

    private static final Pattern VALID_NAME = Pattern.compile("[\\w-][\\w.-]*");

    private static final String ENTRY_NAME_SEPARATOR = "@";

    public static final Zone DEFAULT = new Zone("default-zone");

    private final String name;

    public Zone(String name) {
        if (!VALID_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid cache zone name '" + name
                    + "': only letters, digits, '_', '-' and '.' are allowed, and it cannot start with '.'");
        }
        this.name = name;
    }

    public String value() {
        return name;
    }

    /**
     * @return the name of the folder holding the entry of this zone for the given checksum: the bare checksum
     * for the default zone, {@code <checksum>@<zone>} for the others
     */
    public String buildEntryName(String checksum) {
        if (equals(DEFAULT)) {
            return checksum;
        }
        return checksum + ENTRY_NAME_SEPARATOR + name;
    }

    /**
     * @return true if the folder of that name holds an entry of this zone, whatever its checksum
     */
    public boolean ownsEntry(String entryName) {
        String checksum = StringUtils.substringBefore(entryName, ENTRY_NAME_SEPARATOR);
        return buildEntryName(checksum).equals(entryName);
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public final boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Zone)) {
            return false;
        }

        Zone zone = (Zone) o;
        return name.equals(zone.name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }
}
