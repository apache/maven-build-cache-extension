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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.config.DirName;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Outputs of a previous build are moved aside while the mojos run. The ones which were not rebuilt must come back.
 */
class CacheControllerImplStagingTest {

    @TempDir
    private Path root;

    private final MavenSession session = mock(MavenSession.class);
    private CacheControllerImpl controller;

    @BeforeEach
    void setUp() {
        MavenExecutionRequest request = new DefaultMavenExecutionRequest();
        request.setMultiModuleProjectDirectory(root.toFile());
        when(session.getRequest()).thenReturn(request);
        CacheConfig config = mock(CacheConfig.class);
        when(config.isCacheCompile()).thenReturn(true);
        when(config.getAttachedOutputs())
                .thenReturn(Arrays.asList(dirName("classes/generated"), dirName("classes"), dirName("test-classes")));
        controller = new CacheControllerImpl(null, null, null, null, null, null, config, null, null, null);
    }

    @Test
    void onlyOutputsThatWereNotRebuiltComeBack() throws Exception {
        MavenProject module = module("module");
        write(module, "classes/A.class", "old");
        write(module, "classes/generated/B.class", "old");
        write(module, "test-classes/ATest.class", "old");

        controller.stagePreExistingArtifacts(session, module);
        assertFalse(Files.exists(target(module).resolve("classes")));
        assertFalse(Files.exists(target(module).resolve("test-classes")));
        write(module, "classes/A.class", "new");
        controller.restoreStagedArtifacts(session, module);

        assertEquals("new", read(module, "classes/A.class"));
        assertFalse(Files.exists(target(module).resolve("classes/generated")));
        assertEquals("old", read(module, "test-classes/ATest.class"));
        assertFalse(Files.exists(root.resolve("target/maven-build-cache-extension/org.example/module")));
    }

    @Test
    void otherModulesAreLeftAlone() throws Exception {
        MavenProject first = module("first");
        MavenProject second = module("second");
        write(second, "classes/A.class", "old");

        controller.stagePreExistingArtifacts(session, first);
        controller.stagePreExistingArtifacts(session, second);
        controller.restoreStagedArtifacts(session, first);
        assertFalse(Files.exists(target(second).resolve("classes")));

        controller.restoreStagedArtifacts(session, second);
        assertTrue(Files.exists(target(second).resolve("classes/A.class")));
    }

    @Test
    void modulesWithSimilarCoordinatesAreLeftAlone() throws Exception {
        MavenProject first = module("core.api");
        MavenProject second = module("api");
        second.setGroupId("org.example.core");
        write(second, "classes/A.class", "old");

        controller.stagePreExistingArtifacts(session, second);
        controller.stagePreExistingArtifacts(session, first);
        controller.restoreStagedArtifacts(session, first);
        controller.restoreStagedArtifacts(session, second);

        assertEquals("old", read(second, "classes/A.class"));
    }

    @Test
    void forkLeavesStagingToTheOuterBuild() throws Exception {
        MavenProject module = module("module");
        write(module, "classes/A.class", "old");

        controller.stagePreExistingArtifacts(session, module);
        write(module, "test-classes/ATest.class", "built before the fork");
        controller.stagePreExistingArtifacts(session, module);
        assertTrue(Files.exists(target(module).resolve("test-classes")));
        controller.restoreStagedArtifacts(session, module);
        assertFalse(Files.exists(target(module).resolve("classes")));

        controller.restoreStagedArtifacts(session, module);
        assertEquals("old", read(module, "classes/A.class"));
    }

    @Test
    void leftoversOfAnInterruptedRunAreRemoved() throws Exception {
        MavenProject module = module("module");
        Path leftover = root.resolve("target/maven-build-cache-extension/org.example/module/target/classes/A.class");
        Files.createDirectories(leftover.getParent());
        Files.writeString(leftover, "interrupted");

        controller.stagePreExistingArtifacts(session, module);
        controller.restoreStagedArtifacts(session, module);

        assertFalse(Files.exists(target(module).resolve("classes")));
        assertFalse(Files.exists(root.resolve("target/maven-build-cache-extension/org.example/module")));
    }

    private MavenProject module(String name) {
        MavenProject project = new MavenProject();
        project.setGroupId("org.example");
        project.setArtifactId(name);
        project.setArtifact(
                new DefaultArtifact("org.example", name, "1.0", null, "jar", null, new DefaultArtifactHandler()));
        project.setFile(root.resolve(name).resolve("pom.xml").toFile());
        project.getBuild().setDirectory(root.resolve(name).resolve("target").toString());
        return project;
    }

    private static Path target(MavenProject module) {
        return Path.of(module.getBuild().getDirectory());
    }

    private static void write(MavenProject module, String file, String content) throws Exception {
        Path path = target(module).resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    private static String read(MavenProject module, String file) throws Exception {
        return Files.readString(target(module).resolve(file));
    }

    private static DirName dirName(String value) {
        DirName dirName = new DirName();
        dirName.setValue(value);
        return dirName;
    }
}
