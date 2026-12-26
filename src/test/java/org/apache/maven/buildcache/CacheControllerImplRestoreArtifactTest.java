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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Properties;

import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.ArtifactHandler;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.artifact.versioning.VersionRange;
import org.apache.maven.buildcache.artifact.ArtifactRestorationReport;
import org.apache.maven.buildcache.artifact.RestoredArtifact;
import org.apache.maven.buildcache.xml.Build;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.CacheSource;
import org.apache.maven.buildcache.xml.XmlService;
import org.apache.maven.buildcache.xml.build.Artifact;
import org.apache.maven.buildcache.xml.build.ProjectsInputInfo;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.MavenProjectHelper;
import org.eclipse.aether.RepositorySystem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CacheControllerImplRestoreArtifactTest {

    @TempDir
    Path tempDir;

    private MavenProjectHelper projectHelper;
    private ArtifactHandlerManager artifactHandlerManager;
    private LocalCacheRepository localCache;
    private CacheConfig cacheConfig;
    private RestoredArtifactHandler restoredArtifactHandler;
    private CacheControllerImpl controller;

    @BeforeEach
    void setUp() throws IOException {
        projectHelper = mock(MavenProjectHelper.class);
        artifactHandlerManager = mock(ArtifactHandlerManager.class);
        localCache = mock(LocalCacheRepository.class);
        cacheConfig = mock(CacheConfig.class);
        restoredArtifactHandler = mock(RestoredArtifactHandler.class);

        when(cacheConfig.isRestoreOnDiskArtifacts()).thenReturn(true);
        when(cacheConfig.isLazyRestore()).thenReturn(false);
        when(cacheConfig.isPreservePermissions()).thenReturn(false);
        when(cacheConfig.isPreserveTimestamps()).thenReturn(false);
        when(restoredArtifactHandler.adjustArchiveArtifactVersion(any(), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(2));

        controller = new CacheControllerImpl(
                projectHelper,
                mock(RepositorySystem.class),
                artifactHandlerManager,
                mock(XmlService.class),
                localCache,
                mock(RemoteCacheRepository.class),
                cacheConfig,
                mock(ProjectInputCalculator.class),
                restoredArtifactHandler,
                () -> mock(LifecyclePhasesHelper.class));
    }

    @Test
    void directoryMainArtifactSetsRestoredDirectoryOnExistingProjectArtifact() throws Exception {
        Path projectDir = tempDir.resolve("project");
        Files.createDirectories(projectDir);
        Path cachedZip = createCachedClassesZip("Hello.class", "bytecode");

        ArtifactHandler quarkusHandler = customHandler("quarkus", "jar", true);
        DefaultArtifact originalArtifact = createProjectArtifact("quarkus", quarkusHandler);
        MavenProject project = createProject(projectDir, originalArtifact);

        Artifact artifactDto = createArtifactDto("quarkus", "my-service.jar", "target/classes", true);
        CacheResult cacheResult = createCacheResult(project, artifactDto, cachedZip);

        ArtifactRestorationReport report = controller.restoreProjectArtifacts(cacheResult);

        assertTrue(report.isSuccess());
        assertSame(originalArtifact, project.getArtifact());
        assertEquals(
                projectDir.resolve("target/classes").toFile(),
                project.getArtifact().getFile());
        assertTrue(project.getArtifact().getFile().isDirectory());
        assertTrue(Files.exists(projectDir.resolve("target/classes/Hello.class")));
        assertFalse(project.hasLifecyclePhase("package"));
    }

    @Test
    void directoryMainArtifactWithLazyRestoreStillRestoresAndBindsDirectory() throws Exception {
        when(cacheConfig.isLazyRestore()).thenReturn(true);

        Path projectDir = tempDir.resolve("project-lazy");
        Files.createDirectories(projectDir);
        Path cachedZip = createCachedClassesZip("App.class", "lazy-bytecode");

        ArtifactHandler quarkusHandler = customHandler("quarkus", "jar", true);
        DefaultArtifact originalArtifact = createProjectArtifact("quarkus", quarkusHandler);
        MavenProject project = createProject(projectDir, originalArtifact);

        Artifact artifactDto = createArtifactDto("quarkus", "my-service.jar", "target/classes", true);
        CacheResult cacheResult = createCacheResult(project, artifactDto, cachedZip);

        ArtifactRestorationReport report = controller.restoreProjectArtifacts(cacheResult);

        assertTrue(report.isSuccess());
        assertSame(originalArtifact, project.getArtifact());
        assertEquals(
                projectDir.resolve("target/classes").toFile(),
                project.getArtifact().getFile());
        assertTrue(Files.exists(projectDir.resolve("target/classes/App.class")));
    }

    @Test
    void directoryMainArtifactWithoutDiskRestoreLeavesProjectArtifactUnbound() throws Exception {
        when(cacheConfig.isRestoreOnDiskArtifacts()).thenReturn(false);

        Path projectDir = tempDir.resolve("project-no-disk");
        Files.createDirectories(projectDir);
        Path cachedZip = createCachedClassesZip("App.class", "no-disk-bytecode");

        DefaultArtifact originalArtifact = createProjectArtifact("jar", new DefaultArtifactHandler("jar"));
        MavenProject project = createProject(projectDir, originalArtifact);

        Artifact artifactDto = createArtifactDto("jar", "my-app.jar", "target/classes", true);
        CacheResult cacheResult = createCacheResult(project, artifactDto, cachedZip);

        ArtifactRestorationReport report = controller.restoreProjectArtifacts(cacheResult);

        assertTrue(report.isSuccess());
        assertSame(originalArtifact, project.getArtifact());
        assertNull(project.getArtifact().getFile());
    }

    @Test
    void fileMainArtifactPreservesCustomPackagingArtifactHandler() throws Exception {
        Path projectDir = tempDir.resolve("project-file");
        Files.createDirectories(projectDir);
        Path cachedJar = tempDir.resolve("cached-my-service.jar");
        Files.write(cachedJar, "jar-bytes".getBytes(StandardCharsets.UTF_8));

        // Simulate ArtifactHandlerManager outside project extension realm returning fallback handler
        DefaultArtifactHandler fallbackHandler = new DefaultArtifactHandler("quarkus");
        when(artifactHandlerManager.getArtifactHandler("quarkus")).thenReturn(fallbackHandler);

        ArtifactHandler quarkusHandler = customHandler("quarkus", "jar", true);
        DefaultArtifact originalArtifact = createProjectArtifact("quarkus", quarkusHandler);
        MavenProject project = createProject(projectDir, originalArtifact);

        Artifact artifactDto =
                createArtifactDto("quarkus", "my-service.jar", "target/my-service-1.0.0-SNAPSHOT.jar", false);
        CacheResult cacheResult = createCacheResult(project, artifactDto, cachedJar);

        ArtifactRestorationReport report = controller.restoreProjectArtifacts(cacheResult);

        assertTrue(report.isSuccess());
        assertInstanceOf(RestoredArtifact.class, project.getArtifact());
        assertSame(quarkusHandler, project.getArtifact().getArtifactHandler());
        assertEquals("jar", project.getArtifact().getArtifactHandler().getExtension());
        assertTrue(project.getArtifact().getArtifactHandler().isAddedToClasspath());
        assertTrue(project.hasLifecyclePhase("package"));
    }

    @Test
    void fileMainArtifactPreservesCustomHandlerWhenClassifierIsEmptyString() throws Exception {
        Path projectDir = tempDir.resolve("project-empty-classifier");
        Files.createDirectories(projectDir);
        Path cachedJar = tempDir.resolve("cached-empty-classifier.jar");
        Files.write(cachedJar, "jar-bytes".getBytes(StandardCharsets.UTF_8));

        when(artifactHandlerManager.getArtifactHandler("quarkus")).thenReturn(new DefaultArtifactHandler("quarkus"));

        ArtifactHandler quarkusHandler = customHandler("quarkus", "jar", true);
        DefaultArtifact originalArtifact = createProjectArtifact("quarkus", quarkusHandler);
        MavenProject project = createProject(projectDir, originalArtifact);

        Artifact artifactDto =
                createArtifactDto("quarkus", "my-service.jar", "target/my-service-1.0.0-SNAPSHOT.jar", false);
        artifactDto.setClassifier("");
        CacheResult cacheResult = createCacheResult(project, artifactDto, cachedJar);

        ArtifactRestorationReport report = controller.restoreProjectArtifacts(cacheResult);

        assertTrue(report.isSuccess());
        assertSame(quarkusHandler, project.getArtifact().getArtifactHandler());
    }

    @Test
    void attachedArtifactWithDifferentClassifierUsesArtifactHandlerManager() throws Exception {
        Path projectDir = tempDir.resolve("project-attached");
        Files.createDirectories(projectDir);
        Path cachedMainJar = tempDir.resolve("cached-main.jar");
        Files.write(cachedMainJar, "main-bytes".getBytes(StandardCharsets.UTF_8));
        Path cachedSourcesJar = tempDir.resolve("cached-sources.jar");
        Files.write(cachedSourcesJar, "sources-bytes".getBytes(StandardCharsets.UTF_8));

        ArtifactHandler sourcesHandler = customHandler("java-source", "jar", false);
        when(artifactHandlerManager.getArtifactHandler("java-source")).thenReturn(sourcesHandler);

        ArtifactHandler quarkusHandler = customHandler("quarkus", "jar", true);
        DefaultArtifact originalArtifact = createProjectArtifact("quarkus", quarkusHandler);
        MavenProject project = createProject(projectDir, originalArtifact);

        Artifact mainDto =
                createArtifactDto("quarkus", "my-service.jar", "target/my-service-1.0.0-SNAPSHOT.jar", false);
        Artifact attachedDto =
                createArtifactDto("java-source", "my-service-sources.jar", "target/my-service-sources.jar", false);
        attachedDto.setClassifier("sources");

        org.apache.maven.buildcache.xml.build.Build buildDto = new org.apache.maven.buildcache.xml.build.Build();
        buildDto.setGoals(Collections.singletonList("verify"));
        buildDto.setArtifact(mainDto);
        buildDto.setAttachedArtifacts(Collections.singletonList(attachedDto));
        buildDto.setProjectsInputInfo(new ProjectsInputInfo());
        buildDto.setExecutions(Collections.emptyList());
        buildDto.setHashFunction("XX");
        Build build = new Build(buildDto, CacheSource.LOCAL);
        CacheContext context = new CacheContext(project, new ProjectsInputInfo(), mock(MavenSession.class));
        when(localCache.getArtifactFile(eq(context), eq(CacheSource.LOCAL), eq(mainDto)))
                .thenReturn(cachedMainJar);
        when(localCache.getArtifactFile(eq(context), eq(CacheSource.LOCAL), eq(attachedDto)))
                .thenReturn(cachedSourcesJar);

        ArtifactRestorationReport report = controller.restoreProjectArtifacts(CacheResult.success(build, context));

        assertTrue(report.isSuccess());
        verify(artifactHandlerManager).getArtifactHandler("java-source");
        verify(projectHelper)
                .attachArtifact(
                        eq(project),
                        eq("java-source"),
                        eq("sources"),
                        eq(projectDir.resolve("target/my-service-sources.jar").toFile()));
    }

    @Test
    void failedDirectoryUnzipMarksRestoredFilesInProjectDirectoryForExtraClean() throws Exception {
        when(cacheConfig.isLazyRestore()).thenReturn(true);

        Path projectDir = tempDir.resolve("project-corrupt");
        Files.createDirectories(projectDir);
        Path corruptZip = tempDir.resolve("corrupt-classes.zip");
        Files.write(corruptZip, "not-a-valid-zip".getBytes(StandardCharsets.UTF_8));

        ArtifactHandler quarkusHandler = customHandler("quarkus", "jar", true);
        DefaultArtifact originalArtifact = createProjectArtifact("quarkus", quarkusHandler);
        MavenProject project = createProject(projectDir, originalArtifact);

        Artifact artifactDto = createArtifactDto("quarkus", "my-service.jar", "target/classes", true);
        CacheResult cacheResult = createCacheResult(project, artifactDto, corruptZip);

        ArtifactRestorationReport report = controller.restoreProjectArtifacts(cacheResult);

        assertFalse(report.isSuccess());
        assertTrue(report.isRestoredFilesInProjectDirectory());
        assertNull(project.getArtifact().getFile());
    }

    private Path createCachedClassesZip(String fileName, String content) throws IOException {
        Path sourceDir = Files.createTempDirectory(tempDir, "classes-src-");
        Files.write(sourceDir.resolve(fileName), content.getBytes(StandardCharsets.UTF_8));
        Path zipFile = Files.createTempFile(tempDir, "cached-classes-", ".zip");
        CacheUtils.zip(sourceDir, zipFile, "*", false, false);
        return zipFile;
    }

    private static ArtifactHandler customHandler(String packaging, String extension, boolean addedToClasspath) {
        DefaultArtifactHandler handler = new DefaultArtifactHandler(packaging);
        handler.setExtension(extension);
        handler.setAddedToClasspath(addedToClasspath);
        return handler;
    }

    private static DefaultArtifact createProjectArtifact(String type, ArtifactHandler handler) {
        return new DefaultArtifact(
                "com.example",
                "my-service",
                VersionRange.createFromVersion("1.0.0-SNAPSHOT"),
                null,
                type,
                null,
                handler);
    }

    private static MavenProject createProject(Path basedir, DefaultArtifact artifact) {
        MavenProject project = new MavenProject();
        project.setGroupId(artifact.getGroupId());
        project.setArtifactId(artifact.getArtifactId());
        project.setVersion(artifact.getVersion());
        project.setFile(basedir.resolve("pom.xml").toFile());
        project.setArtifact(artifact);
        project.getModel().setProperties(new Properties());
        return project;
    }

    private static Artifact createArtifactDto(String type, String fileName, String filePath, boolean isDirectory) {
        Artifact dto = new Artifact();
        dto.setGroupId("com.example");
        dto.setArtifactId("my-service");
        dto.setVersion("1.0.0-SNAPSHOT");
        dto.setType(type);
        dto.setFileName(fileName);
        dto.setFilePath(filePath);
        dto.setIsDirectory(isDirectory);
        return dto;
    }

    private CacheResult createCacheResult(MavenProject project, Artifact artifactDto, Path cachedFile)
            throws IOException {
        org.apache.maven.buildcache.xml.build.Build buildDto = new org.apache.maven.buildcache.xml.build.Build();
        buildDto.setGoals(Collections.singletonList("verify"));
        buildDto.setArtifact(artifactDto);
        buildDto.setAttachedArtifacts(Collections.emptyList());
        buildDto.setProjectsInputInfo(new ProjectsInputInfo());
        buildDto.setExecutions(Collections.emptyList());
        buildDto.setHashFunction("XX");
        Build build = new Build(buildDto, CacheSource.LOCAL);
        CacheContext context = new CacheContext(project, new ProjectsInputInfo(), mock(MavenSession.class));
        when(localCache.getArtifactFile(eq(context), eq(CacheSource.LOCAL), eq(artifactDto)))
                .thenReturn(cachedFile);
        return CacheResult.success(build, context);
    }
}
