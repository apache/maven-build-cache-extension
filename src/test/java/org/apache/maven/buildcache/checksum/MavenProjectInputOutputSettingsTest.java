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

import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.buildcache.CacheDiff;
import org.apache.maven.buildcache.MultiModuleSupport;
import org.apache.maven.buildcache.NormalizedModelProvider;
import org.apache.maven.buildcache.ProjectInputCalculator;
import org.apache.maven.buildcache.RemoteCacheRepository;
import org.apache.maven.buildcache.hash.HashFactory;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.build.Build;
import org.apache.maven.buildcache.xml.build.DigestItem;
import org.apache.maven.buildcache.xml.build.ProjectsInputInfo;
import org.apache.maven.buildcache.xml.config.DirName;
import org.apache.maven.buildcache.xml.diff.Mismatch;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Model;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Settings which decide what is stored in a cache entry have to be part of its key.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MavenProjectInputOutputSettingsTest {

    @Mock
    private MavenProject project;

    @Mock
    private NormalizedModelProvider normalizedModelProvider;

    @Mock
    private CacheConfig config;

    @Mock
    private MultiModuleSupport multiModuleSupport;

    @Mock
    private ProjectInputCalculator projectInputCalculator;

    @Mock
    private MavenSession session;

    @Mock
    private RepositorySystem repoSystem;

    @Mock
    private RemoteCacheRepository remoteCache;

    @Mock
    private ArtifactHandlerManager artifactHandlerManager;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        org.apache.maven.model.Build build = new org.apache.maven.model.Build();
        build.setDirectory(tempDir.resolve("target").toString());
        build.setOutputDirectory(tempDir.resolve("target/classes").toString());
        build.setTestOutputDirectory(tempDir.resolve("target/test-classes").toString());
        build.setSourceDirectory(tempDir.resolve("src/main/java").toString());
        build.setTestSourceDirectory(tempDir.resolve("src/test/java").toString());
        when(project.getBasedir()).thenReturn(tempDir.toFile());
        when(project.getProperties()).thenReturn(new Properties());
        when(project.getBuild()).thenReturn(build);
        when(project.getPackaging()).thenReturn("jar");
        when(normalizedModelProvider.normalizedModel(any())).thenReturn(new Model());

        when(config.getDefaultGlob()).thenReturn("*");
        when(config.isProcessPlugins()).thenReturn("false");
        // the buffer of this algorithm is limited to the announced number of items
        when(config.getHashFactory()).thenReturn(HashFactory.XX);
        when(config.isCacheCompile()).thenReturn(true);
        when(config.isPreservePermissions()).thenReturn(true);
        when(config.isPreserveTimestamps()).thenReturn(true);
    }

    @Test
    void defaultsAreNotPartOfTheKey() throws Exception {
        assertEquals(
                List.of("pom"),
                calculate().getItems().stream().map(DigestItem::getType).toList());
    }

    @Test
    void attachedOutputs() throws Exception {
        String none = calculate().getChecksum();
        when(config.getAttachedOutputs()).thenReturn(List.of(dirName("classes", "*")));
        String classes = calculate().getChecksum();
        when(config.getAttachedOutputs()).thenReturn(List.of(dirName("classes", "*.class")));
        String glob = calculate().getChecksum();

        assertNotEquals(none, classes);
        assertNotEquals(classes, glob);
    }

    @Test
    void excludePatterns() throws Exception {
        String none = calculate().getChecksum();
        when(config.getExcludePatterns()).thenReturn(List.of(Pattern.compile(".*\\.zip")));

        assertNotEquals(none, calculate().getChecksum());
    }

    @Test
    void cacheCompile() throws Exception {
        String enabled = calculate().getChecksum();
        when(config.isCacheCompile()).thenReturn(false);

        assertNotEquals(enabled, calculate().getChecksum());
    }

    @Test
    void preservePermissionsAndTimestamps() throws Exception {
        String both = calculate().getChecksum();
        when(config.isPreservePermissions()).thenReturn(false);
        String timestamps = calculate().getChecksum();
        when(config.isPreservePermissions()).thenReturn(true);
        when(config.isPreserveTimestamps()).thenReturn(false);
        String permissions = calculate().getChecksum();

        assertNotEquals(both, timestamps);
        assertNotEquals(both, permissions);
        assertNotEquals(timestamps, permissions);
    }

    @Test
    void differenceIsReported() throws Exception {
        Build baseline = build(calculate());
        when(config.getAttachedOutputs()).thenReturn(List.of(dirName("classes", "*")));
        Build current = build(calculate());

        assertEquals(
                List.of("output settings"),
                new CacheDiff(current, baseline, config)
                        .compare().getMismatches().stream()
                                .map(Mismatch::getItem)
                                .toList());
        assertEquals(
                List.of(), new CacheDiff(current, current, config).compare().getMismatches());
    }

    private static Build build(ProjectsInputInfo inputInfo) {
        Build build = new Build();
        build.setProjectsInputInfo(inputInfo);
        return build;
    }

    private static DirName dirName(String value, String glob) {
        DirName dirName = new DirName();
        dirName.setValue(value);
        dirName.setGlob(glob);
        return dirName;
    }

    private ProjectsInputInfo calculate() throws Exception {
        return new MavenProjectInput(
                        project,
                        normalizedModelProvider,
                        multiModuleSupport,
                        projectInputCalculator,
                        session,
                        config,
                        repoSystem,
                        remoteCache,
                        artifactHandlerManager)
                .calculateChecksum();
    }
}
