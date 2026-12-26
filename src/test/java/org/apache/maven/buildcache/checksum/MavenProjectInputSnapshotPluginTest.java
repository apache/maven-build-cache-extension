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
import java.util.Collections;
import java.util.Optional;

import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.buildcache.MultiModuleSupport;
import org.apache.maven.buildcache.ProjectInputCalculator;
import org.apache.maven.buildcache.RemoteCacheRepository;
import org.apache.maven.buildcache.hash.HashFactory;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.build.ProjectsInputInfo;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The code of a SNAPSHOT build plugin can change while its version stays the same, so it must be in the checksum.
 */
class MavenProjectInputSnapshotPluginTest {

    @TempDir
    private Path basedir;

    private final Build build = new Build();
    private final Plugin plugin = new Plugin();
    private final RepositorySystem repoSystem = mock(RepositorySystem.class);
    private final MultiModuleSupport multiModuleSupport = mock(MultiModuleSupport.class);
    private final ProjectInputCalculator inputCalculator = mock(ProjectInputCalculator.class);
    private Path pluginJar;

    @BeforeEach
    void setUp() {
        build.setDirectory(basedir.resolve("target").toString());
        build.setOutputDirectory(basedir.resolve("target/classes").toString());
        build.setTestOutputDirectory(basedir.resolve("target/test-classes").toString());
        build.setSourceDirectory(basedir.resolve("src/main/java").toString());
        build.setTestSourceDirectory(basedir.resolve("src/test/java").toString());

        plugin.setGroupId("org.example");
        plugin.setArtifactId("example-maven-plugin");
        plugin.setVersion("1.0-SNAPSHOT");
        build.addPlugin(plugin);
        pluginJar = basedir.resolve("plugin.jar");
    }

    @Test
    void changedSnapshotPluginChangesTheChecksum() throws Exception {
        assertNotEquals(checksumWithPluginJar("one"), checksumWithPluginJar("two"));
    }

    @Test
    void releasedPluginIsNotResolved() throws Exception {
        plugin.setVersion("1.0");

        assertEquals(checksumWithPluginJar("one"), checksumWithPluginJar("two"));
    }

    @Test
    void pluginOfTheReactorUsesItsProjectChecksum() throws Exception {
        MavenProject pluginProject = reactorProject("example-maven-plugin");
        String before = checksumWithPluginProject(pluginProject, "one");

        assertNotEquals(before, checksumWithPluginProject(pluginProject, "two"));
    }

    @Test
    void pluginBuiltFromTheProjectIsLeftOut() throws Exception {
        MavenProject pluginProject = pluginProjectDependingOnApp("jar");

        assertEquals(checksumWithPluginProject(pluginProject, "one"), checksumWithPluginProject(pluginProject, "two"));
    }

    @Test
    void pluginWithAPomDependencyOnTheProjectIsKept() throws Exception {
        MavenProject pluginProject = pluginProjectDependingOnApp("pom");
        String before = checksumWithPluginProject(pluginProject, "one");

        assertNotEquals(before, checksumWithPluginProject(pluginProject, "two"));
    }

    private MavenProject pluginProjectDependingOnApp(String type) {
        Dependency dependency = new Dependency();
        dependency.setGroupId("org.example");
        dependency.setArtifactId("app");
        dependency.setVersion("1.0-SNAPSHOT");
        dependency.setType(type);
        reactorProject("app");
        MavenProject pluginProject = reactorProject("example-maven-plugin");
        pluginProject.getDependencies().add(dependency);
        return pluginProject;
    }

    private MavenProject reactorProject(String artifactId) {
        MavenProject reactorProject = new MavenProject();
        reactorProject.setGroupId("org.example");
        reactorProject.setArtifactId(artifactId);
        reactorProject.setVersion("1.0-SNAPSHOT");
        when(multiModuleSupport.tryToResolveProject("org.example", artifactId, "1.0-SNAPSHOT"))
                .thenReturn(Optional.of(reactorProject));
        return reactorProject;
    }

    private String checksumWithPluginProject(MavenProject pluginProject, String pluginChecksum) throws Exception {
        ProjectsInputInfo inputInfo = new ProjectsInputInfo();
        inputInfo.setChecksum(HashFactory.XX.createAlgorithm().hash(pluginChecksum.getBytes()));
        when(inputCalculator.calculateInput(pluginProject)).thenReturn(inputInfo);
        return checksum();
    }

    private String checksumWithPluginJar(String jarContent) throws Exception {
        Files.write(pluginJar, jarContent.getBytes());
        ArtifactResult result = new ArtifactResult(new ArtifactRequest());
        result.setArtifact(
                new DefaultArtifact("org.example:example-maven-plugin:1.0-SNAPSHOT").setFile(pluginJar.toFile()));
        when(repoSystem.resolveArtifact(any(), any(ArtifactRequest.class))).thenReturn(result);
        return checksum();
    }

    private String checksum() throws Exception {
        MavenProject project = new MavenProject();
        project.setFile(basedir.resolve("pom.xml").toFile());
        project.getModel().setBuild(build);
        project.getModel().setGroupId("org.example");
        project.getModel().setArtifactId("app");
        project.getModel().setVersion("1.0-SNAPSHOT");
        project.setPluginArtifactRepositories(Collections.emptyList());

        CacheConfig config = mock(CacheConfig.class);
        when(config.getDefaultGlob()).thenReturn("*");
        when(config.isProcessPlugins()).thenReturn("false");
        when(config.getHashFactory()).thenReturn(HashFactory.XX);

        ArtifactHandlerManager artifactHandlerManager = mock(ArtifactHandlerManager.class);
        when(artifactHandlerManager.getArtifactHandler(anyString())).thenReturn(new DefaultArtifactHandler("jar"));
        return new MavenProjectInput(
                        project,
                        it -> new Model(),
                        multiModuleSupport,
                        inputCalculator,
                        mock(MavenSession.class),
                        config,
                        repoSystem,
                        mock(RemoteCacheRepository.class),
                        artifactHandlerManager)
                .calculateChecksum()
                .getChecksum();
    }
}
