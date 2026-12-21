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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.maven.buildcache.xml.XmlService;
import org.apache.maven.model.Build;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheControllerImplGeneratedSourceRootsTest {

    @TempDir
    Path tempDir;

    @Test
    void collectsOnlyAttachedGeneratedSourceRootsInsideBuildDirectory() throws Exception {
        Path projectDir = tempDir.resolve("proj");
        Path regularSrc = Files.createDirectories(projectDir.resolve("src/main/java"));
        Path protobufRoot = Files.createDirectories(projectDir.resolve("target/generated-sources/protobuf"));
        Path extraRoot = Files.createDirectories(projectDir.resolve("target/extra-gen"));
        Path unattachedRoot = Files.createDirectories(projectDir.resolve("target/unattached-gen"));
        Path missingRoot = projectDir.resolve("target/generated-sources/missing");

        MavenProject project = createProject(projectDir);
        List<String> sourceRoots = Arrays.asList(
                regularSrc.toString(),
                protobufRoot.toString(),
                extraRoot.toString(),
                protobufRoot.toString(), // duplicate
                unattachedRoot.toString(),
                missingRoot.toString());

        List<Path> attachedRelativeDirs =
                Arrays.asList(Paths.get("target/generated-sources"), Paths.get("target/extra-gen"));

        List<String> recorded =
                CacheControllerImpl.collectGeneratedSourceRoots(project, sourceRoots, attachedRelativeDirs);

        assertEquals(Arrays.asList("target/generated-sources/protobuf", "target/extra-gen"), recorded);
    }

    @Test
    void collectsGeneratedSourceRootsWhenBasedirIsSymlinkedAndSourceRootIsCanonical() throws Exception {
        Path realProjectDir = Files.createDirectories(tempDir.resolve("real-proj"));
        Path protobufRoot = Files.createDirectories(realProjectDir.resolve("target/generated-sources/protobuf"));
        Path linkedProjectDir = createSymlinkOrAssume(tempDir.resolve("link-proj"), realProjectDir);

        MavenProject project = createProject(linkedProjectDir);
        List<String> recorded = CacheControllerImpl.collectGeneratedSourceRoots(
                project,
                Collections.singletonList(protobufRoot.toRealPath().toString()),
                Collections.singletonList(Paths.get("target/generated-sources")));

        assertEquals(Collections.singletonList("target/generated-sources/protobuf"), recorded);
    }

    @Test
    void returnsEmptyWhenNoAttachedDirsOrBuildDirectoryMissing() throws Exception {
        Path projectDir = tempDir.resolve("proj-empty");
        Path protobufRoot = Files.createDirectories(projectDir.resolve("target/generated-sources/protobuf"));

        MavenProject project = createProject(projectDir);
        assertTrue(CacheControllerImpl.collectGeneratedSourceRoots(
                        project, Collections.singletonList(protobufRoot.toString()), Collections.emptyList())
                .isEmpty());

        project.getBuild().setDirectory("  ");
        assertTrue(CacheControllerImpl.collectGeneratedSourceRoots(
                        project,
                        Collections.singletonList(protobufRoot.toString()),
                        Collections.singletonList(Paths.get("target/generated-sources")))
                .isEmpty());

        project.getBuild().setDirectory(null);
        assertTrue(CacheControllerImpl.collectGeneratedSourceRoots(
                        project,
                        Collections.singletonList(protobufRoot.toString()),
                        Collections.singletonList(Paths.get("target/generated-sources")))
                .isEmpty());
    }

    @Test
    void resolvesExistingRestoredSourceRootsAndSkipsMissingOnes() throws Exception {
        Path projectDir = tempDir.resolve("proj-restore");
        Path existingRoot = Files.createDirectories(projectDir.resolve("target/generated-sources/protobuf"));

        MavenProject project = createProject(projectDir);
        List<Path> resolved = CacheControllerImpl.resolveRestoredSourceRoots(
                project, Arrays.asList("target/generated-sources/protobuf", "target/generated-sources/missing"));

        assertEquals(Collections.singletonList(existingRoot.toRealPath()), resolved);
    }

    @Test
    void rejectsTraversalAbsoluteNonTargetAndSymlinkEscapePaths() throws Exception {
        Path projectDir = Files.createDirectories(tempDir.resolve("proj-sec"));
        Files.createDirectories(projectDir.resolve("target"));
        Files.createDirectories(projectDir.resolve("src/main/java"));
        Path outsideDir = Files.createDirectories(tempDir.resolve("outside"));

        MavenProject project = createProject(projectDir);

        assertThrows(
                RuntimeException.class,
                () -> CacheControllerImpl.validateSourceRootEntries(project, Collections.singletonList("../outside")));
        assertThrows(
                RuntimeException.class,
                () -> CacheControllerImpl.validateSourceRootEntries(
                        project,
                        Collections.singletonList(outsideDir.toAbsolutePath().toString())));
        assertThrows(
                RuntimeException.class,
                () -> CacheControllerImpl.validateSourceRootEntries(
                        project, Collections.singletonList("src/main/java")));
        assertThrows(
                RuntimeException.class,
                () -> CacheControllerImpl.validateSourceRootEntries(project, Collections.singletonList(".")));
    }

    @Test
    void rejectsSymlinkEscapeWhenResolvingRestoredSourceRoots() throws Exception {
        Path projectDir = Files.createDirectories(tempDir.resolve("proj-symlink-sec"));
        Path targetDir = Files.createDirectories(projectDir.resolve("target"));
        Path outsideDir = Files.createDirectories(tempDir.resolve("outside-symlink"));
        createSymlinkOrAssume(targetDir.resolve("escape-link"), outsideDir);

        MavenProject project = createProject(projectDir);
        assertThrows(
                RuntimeException.class,
                () -> CacheControllerImpl.resolveRestoredSourceRoots(
                        project, Collections.singletonList("target/escape-link")));
    }

    private static Path createSymlinkOrAssume(Path link, Path target) {
        try {
            return Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            Assumptions.assumeTrue(false, "Symbolic links not supported in this environment: " + e.getMessage());
            return link;
        }
    }

    @Test
    void legacyBuildInfoWithoutSourceRootsDeserializesToEmptyLists() {
        String legacyXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<build xmlns=\"http://maven.apache.org/BUILD-CACHE-BUILD/1.4.0\">\n"
                + "  <cacheImplementationVersion>v1</cacheImplementationVersion>\n"
                + "  <hashFunction>XX</hashFunction>\n"
                + "  <goals><goal>compile</goal></goals>\n"
                + "</build>\n";
        org.apache.maven.buildcache.xml.build.Build dto =
                new XmlService().loadBuild(legacyXml.getBytes(StandardCharsets.UTF_8));
        org.apache.maven.buildcache.xml.Build build =
                new org.apache.maven.buildcache.xml.Build(dto, org.apache.maven.buildcache.xml.CacheSource.LOCAL);

        assertTrue(build.getCompileSourceRoots().isEmpty());
        assertTrue(build.getTestCompileSourceRoots().isEmpty());
    }

    private static MavenProject createProject(Path projectDir) {
        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        Build build = new Build();
        build.setDirectory(projectDir.resolve("target").toString());
        project.setBuild(build);
        return project;
    }
}
