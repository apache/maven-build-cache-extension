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

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.buildcache.MultiModuleSupport;
import org.apache.maven.buildcache.ProjectInputCalculator;
import org.apache.maven.buildcache.RemoteCacheRepository;
import org.apache.maven.buildcache.hash.HashFactory;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Maven builds what is behind a linked source directory, so those files must be in the checksum.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "creating symbolic links needs extra rights")
class MavenProjectInputSymlinkTest {

    @TempDir
    private Path basedir;

    private final Build build = new Build();
    private Path sharedFile;

    @BeforeEach
    void setUp() throws Exception {
        build.setDirectory(basedir.resolve("target").toString());
        build.setOutputDirectory(basedir.resolve("target/classes").toString());
        build.setTestOutputDirectory(basedir.resolve("target/test-classes").toString());
        build.setSourceDirectory(basedir.resolve("src/main/java").toString());
        build.setTestSourceDirectory(basedir.resolve("src/test/java").toString());

        sharedFile = basedir.resolve("shared/Shared.java");
        Files.createDirectories(sharedFile.getParent());
        Files.write(sharedFile, "one".getBytes());
    }

    @Test
    void linkedSourceDirectory() throws Exception {
        link("src/main/java", "shared");
        assertChangeIsSeen();
    }

    @Test
    void linkedDirectoryInsideTheSources() throws Exception {
        link("src/main/java/org/shared", "shared");
        assertChangeIsSeen();
    }

    @Test
    void linkLoopIsSkipped() throws Exception {
        link("src/main/java", "shared");
        link("shared/loop", "shared");
        assertChangeIsSeen();
    }

    private void link(String from, String to) throws Exception {
        Path link = basedir.resolve(from);
        Files.createDirectories(link.getParent());
        Files.createSymbolicLink(link, basedir.resolve(to));
    }

    private void assertChangeIsSeen() throws Exception {
        String before = checksum();
        Files.write(sharedFile, "two".getBytes());
        assertNotEquals(before, checksum());
    }

    private String checksum() throws Exception {
        MavenProject project = new MavenProject();
        project.setFile(basedir.resolve("pom.xml").toFile());
        project.getModel().setBuild(build);
        CacheConfig config = mock(CacheConfig.class);
        when(config.getDefaultGlob()).thenReturn("*");
        when(config.isProcessPlugins()).thenReturn("false");
        when(config.getHashFactory()).thenReturn(HashFactory.XX);
        return new MavenProjectInput(
                        project,
                        it -> new Model(),
                        mock(MultiModuleSupport.class),
                        mock(ProjectInputCalculator.class),
                        mock(MavenSession.class),
                        config,
                        mock(RepositorySystem.class),
                        mock(RemoteCacheRepository.class),
                        mock(ArtifactHandlerManager.class))
                .calculateChecksum()
                .getChecksum();
    }
}
