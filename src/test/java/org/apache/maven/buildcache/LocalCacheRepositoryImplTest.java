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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.XmlService;
import org.apache.maven.buildcache.xml.build.ProjectsInputInfo;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.apache.maven.buildcache.checksum.MavenProjectInput.CACHE_IMPLEMENTATION_VERSION;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalCacheRepositoryImplTest {

    private CacheConfig cacheConfig;
    private LocalCacheRepositoryImpl repository;
    private CacheContext context;
    private Path defaultZoneEntry;
    private Path ciZoneEntry;

    @BeforeEach
    void setUp(@TempDir Path cacheLocation) throws IOException {
        cacheConfig = mock(CacheConfig.class);
        when(cacheConfig.getLocalRepositoryLocation()).thenReturn(cacheLocation.toString());
        when(cacheConfig.getMaxLocalBuildsCached()).thenReturn(1);
        repository =
                new LocalCacheRepositoryImpl(mock(RemoteCacheRepository.class), mock(XmlService.class), cacheConfig);

        MavenProject project = new MavenProject();
        project.setGroupId("group");
        project.setArtifactId("artifact");
        ProjectsInputInfo inputInfo = new ProjectsInputInfo();
        inputInfo.setChecksum("new");
        context = new CacheContext(project, inputInfo, mock(MavenSession.class));

        Path projectCache = cacheLocation
                .resolve(CACHE_IMPLEMENTATION_VERSION)
                .resolve("group")
                .resolve("artifact");
        defaultZoneEntry = Files.createDirectories(projectCache.resolve("old"));
        ciZoneEntry = Files.createDirectories(projectCache.resolve("old@ci"));
    }

    @Test
    void savingToTheDefaultZoneOnlyEvictsItsOwnEntries() throws IOException {
        repository.beforeSave(context, Zone.DEFAULT);

        assertFalse(Files.exists(defaultZoneEntry));
        assertTrue(Files.exists(ciZoneEntry));
    }

    @Test
    void savingToANamedZoneOnlyEvictsItsOwnEntries() throws IOException {
        repository.beforeSave(context, new Zone("ci"));

        assertTrue(Files.exists(defaultZoneEntry));
        assertFalse(Files.exists(ciZoneEntry));
    }

    @Test
    void savingEvictsTheOldEntriesOfAZoneThatIsOnlyRead() throws IOException {
        Zone ci = new Zone("ci");
        Path currentCiZoneEntry = Files.createDirectories(ciZoneEntry.resolveSibling("new@ci"));
        when(cacheConfig.getInputZones()).thenReturn(Arrays.asList(new Zone("dev"), ci));

        repository.beforeSave(context, new Zone("dev"));

        assertFalse(Files.exists(ciZoneEntry));
        assertTrue(Files.exists(currentCiZoneEntry));
        assertTrue(Files.exists(defaultZoneEntry));
    }
}
