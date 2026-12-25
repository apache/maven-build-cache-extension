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
import java.nio.file.Path;

import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.CacheSource;
import org.apache.maven.buildcache.xml.XmlService;
import org.apache.maven.buildcache.xml.build.Artifact;
import org.apache.maven.buildcache.xml.build.ProjectsInputInfo;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The names of the cached files come from the build info, which can be downloaded. They must stay in the cache entry.
 */
class LocalCacheRepositoryImplTest {

    @TempDir
    private Path cache;

    private final RemoteCacheRepository remote = mock(RemoteCacheRepository.class);

    @Test
    void fileNamesOutsideOfTheCacheEntryAreRefused() throws Exception {
        for (String name : new String[] {"../outside.jar", "../../../../../outside.jar", "/tmp/outside.jar"}) {
            for (CacheSource source : new CacheSource[] {CacheSource.LOCAL, CacheSource.REMOTE}) {
                assertThrows(IOException.class, () -> getArtifactFile(source, name), name);
            }
        }
        verify(remote, never()).getArtifactContent(any(), any(), any());
    }

    @Test
    void plainFileNameIsAccepted() throws Exception {
        assertEquals(
                cache.resolve("v1.2/org.example/app/checksum/remote-id/app.jar"),
                getArtifactFile(CacheSource.REMOTE, "app.jar"));
    }

    private Path getArtifactFile(CacheSource source, String fileName) throws IOException {
        CacheConfig config = mock(CacheConfig.class);
        when(config.getLocalRepositoryLocation()).thenReturn(cache.toString());
        when(config.getId()).thenReturn("remote-id");
        when(config.isRemoteCacheEnabled()).thenReturn(true);
        MavenProject project = new MavenProject();
        project.setGroupId("org.example");
        project.setArtifactId("app");
        ProjectsInputInfo inputInfo = new ProjectsInputInfo();
        inputInfo.setChecksum("checksum");
        Artifact artifact = new Artifact();
        artifact.setFileName(fileName);
        return new LocalCacheRepositoryImpl(remote, mock(XmlService.class), config)
                .getArtifactFile(new CacheContext(project, inputInfo, mock(MavenSession.class)), source, artifact);
    }
}
