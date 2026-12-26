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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.buildcache.MultiModuleSupport;
import org.apache.maven.buildcache.ProjectInputCalculator;
import org.apache.maven.buildcache.RemoteCacheRepository;
import org.apache.maven.buildcache.hash.HashFactory;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Resource;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The value of a property used in a filtered resource is part of the build output, so it must be in the checksum.
 */
class MavenProjectInputFilteredPropertiesTest {

    @TempDir
    private Path basedir;

    private final Build build = new Build();
    private final Resource resource = new Resource();
    private final Properties properties = new Properties();
    private final Properties userProperties = new Properties();
    private String name = "app";
    private String version = "1.0";
    private String rootDir = "/some/checkout";

    @BeforeEach
    void setUp() {
        build.setDirectory(basedir.resolve("target").toString());
        build.setOutputDirectory(basedir.resolve("target/classes").toString());
        build.setTestOutputDirectory(basedir.resolve("target/test-classes").toString());
        build.setSourceDirectory(basedir.resolve("src/main/java").toString());
        build.setTestSourceDirectory(basedir.resolve("src/test/java").toString());
        resource.setDirectory("src/main/resources");
        resource.setFiltering(true);
        build.addResource(resource);
        properties.setProperty("label", "one");
        properties.setProperty("unused", "one");
    }

    @Test
    void usedPropertyChangesTheChecksum() throws Exception {
        for (String content : new String[] {"label=${label}", "label=@label@"}) {
            writeResource(content);
            properties.setProperty("label", "one");
            String before = checksum();
            properties.setProperty("label", "two");
            assertNotEquals(before, checksum(), content);
        }
    }

    @Test
    void commandLineValueChangesTheChecksum() throws Exception {
        writeResource("label=${label}");
        String before = checksum();
        userProperties.setProperty("label", "two");
        assertNotEquals(before, checksum());
    }

    @Test
    void valueOnlyGivenOnTheCommandLineChangesTheChecksum() throws Exception {
        writeResource("label=${other}");
        String before = checksum();
        userProperties.setProperty("other", "two");
        assertNotEquals(before, checksum());
    }

    @Test
    void filterFileChangesTheChecksum() throws Exception {
        Path filter = basedir.resolve("filter.properties");
        build.addFilter("filter.properties");
        Files.write(filter, "label=one".getBytes());
        String before = checksum();
        Files.write(filter, "label=two".getBytes());
        assertNotEquals(before, checksum());
    }

    @Test
    void sameValueForAnotherPropertyChangesTheChecksum() throws Exception {
        writeResource("${first} ${second}");
        userProperties.setProperty("first", "one");
        String before = checksum();
        userProperties.clear();
        userProperties.setProperty("second", "one");
        assertNotEquals(before, checksum());
    }

    @Test
    void propertyUsedInAFilterFileChangesTheChecksum() throws Exception {
        writeResource("${other}");
        build.addFilter("filter.properties");
        Files.write(basedir.resolve("filter.properties"), "other=${label}".getBytes());
        String before = checksum();
        properties.setProperty("label", "two");
        assertNotEquals(before, checksum());
    }

    @Test
    void projectNameChangesTheChecksum() throws Exception {
        writeResource("${project.name}");
        name = "one";
        String before = checksum();
        name = "two";
        assertNotEquals(before, checksum());
    }

    @Test
    void projectVersionKeepsTheChecksum() throws Exception {
        writeResource("${project.version} ${project.build.directory}");
        String before = checksum();
        version = "2.0";
        assertEquals(before, checksum());
    }

    @Test
    void locationOfTheRootProjectKeepsTheChecksum() throws Exception {
        writeResource("${label}");
        properties.setProperty("label", new File(rootDir, "shared").getPath());
        String before = checksum();
        rootDir = "/other/checkout";
        properties.setProperty("label", new File(rootDir, "shared").getPath());
        assertEquals(before, checksum());
    }

    @Test
    void unusedPropertyKeepsTheChecksum() throws Exception {
        writeResource("label=${label}");
        String before = checksum();
        properties.setProperty("unused", "two");
        assertEquals(before, checksum());
    }

    @Test
    void propertyInUnfilteredResourceKeepsTheChecksum() throws Exception {
        resource.setFiltering(false);
        writeResource("label=${label}");
        String before = checksum();
        properties.setProperty("label", "two");
        assertEquals(before, checksum());
    }

    private void writeResource(String content) throws Exception {
        Path file = basedir.resolve("src/main/resources/app.properties");
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes());
    }

    private String checksum() throws Exception {
        MavenProject project = new MavenProject();
        project.setFile(basedir.resolve("pom.xml").toFile());
        project.getModel().setBuild(build);
        project.getModel().setProperties(properties);
        project.getModel().setName(name);
        project.getModel().setVersion(version);

        CacheConfig config = mock(CacheConfig.class);
        when(config.getDefaultGlob()).thenReturn("*");
        when(config.isProcessPlugins()).thenReturn("false");
        when(config.getHashFactory()).thenReturn(HashFactory.XX);

        MavenSession session = mock(MavenSession.class);
        MavenExecutionRequest request = new DefaultMavenExecutionRequest();
        request.setMultiModuleProjectDirectory(new File(rootDir));
        when(session.getRequest()).thenReturn(request);
        when(session.getSystemProperties()).thenReturn(new Properties());
        when(session.getUserProperties()).thenReturn(userProperties);
        return new MavenProjectInput(
                        project,
                        it -> new Model(),
                        mock(MultiModuleSupport.class),
                        mock(ProjectInputCalculator.class),
                        session,
                        config,
                        mock(RepositorySystem.class),
                        mock(RemoteCacheRepository.class),
                        mock(ArtifactHandlerManager.class))
                .calculateChecksum()
                .getChecksum();
    }
}
