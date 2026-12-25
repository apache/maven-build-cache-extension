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
package org.apache.maven.buildcache.checksum;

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
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MavenProjectInputTest {

    private static final String DEFAULT_GLOB = "*";

    @Test
    void testCollectFilteredFiles() {
        List<Path> collectedFiles = new ArrayList<>();
        MavenProjectInput.walkDirectoryFiles(
                Paths.get("src/test/resources/test-folder"),
                collectedFiles,
                DEFAULT_GLOB,
                false,
                it -> it.getFileName().toString().endsWith("pom.xml"));
        assertEquals(0, collectedFiles.size()); // pom is filtered out by the "mustBeSkipped" predicate
    }

    @Test
    void testCollectNonFilteredFiles() {
        List<Path> collectedFiles = new ArrayList<>();
        MavenProjectInput.walkDirectoryFiles(
                Paths.get("src/test/resources/test-folder"), collectedFiles, DEFAULT_GLOB, false, it -> false);
        assertEquals(1, collectedFiles.size()); // pom is not filtered out by the "mustBeSkipped" predicate
    }

    @Test
    void testHiddenFilesSkippedByDefault() {
        List<Path> collectedFiles = new ArrayList<>();
        MavenProjectInput.walkDirectoryFiles(
                Paths.get("src/test/resources/test-folder"), collectedFiles, DEFAULT_GLOB, false, it -> false);
        assertEquals(1, collectedFiles.size()); // only the non-hidden pom is collected; .hidden-pom.xml is skipped
        assertEquals("test-pom.xml", collectedFiles.get(0).getFileName().toString());
    }

    @Test
    void testHiddenFilesCollectedWhenIncludeHiddenIsTrue() {
        List<Path> collectedFiles = new ArrayList<>();
        MavenProjectInput.walkDirectoryFiles(
                Paths.get("src/test/resources/test-folder"), collectedFiles, DEFAULT_GLOB, true, it -> false);
        assertEquals(2, collectedFiles.size()); // both the non-hidden and the hidden pom are collected
    }

    @Test
    void testFilesDifferingOnlyByCaseAreAllKept() {
        SortedSet<Path> files = new TreeSet<>(new MavenProjectInput.PathIgnoringCaseComparator());
        files.addAll(Arrays.asList(Paths.get("foo.txt"), Paths.get("Foo.txt"), Paths.get("Foo.txt")));
        assertEquals(2, files.size());
    }
}
