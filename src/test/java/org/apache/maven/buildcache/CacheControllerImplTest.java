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

import javax.inject.Provider;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.buildcache.artifact.OutputType;
import org.apache.maven.buildcache.hash.HashFactory;
import org.apache.maven.buildcache.xml.Build;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.XmlService;
import org.apache.maven.buildcache.xml.build.Artifact;
import org.apache.maven.buildcache.xml.build.ProjectsInputInfo;
import org.apache.maven.buildcache.xml.config.DirName;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.MavenProjectHelper;
import org.eclipse.aether.RepositorySystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CacheControllerImplTest {

    @Test
    void saveDoesNotAttachInternalCacheZipsToMavenProject(@TempDir Path tempDir) throws Exception {
        Path targetDir = tempDir.resolve("target");
        Path generatedSources = targetDir.resolve("generated-sources/gen");
        Path extraOutputs = targetDir.resolve("extra");
        Files.createDirectories(generatedSources);
        Files.createDirectories(extraOutputs);

        Files.write(generatedSources.resolve("Gen.java"), "class Gen {}".getBytes(StandardCharsets.UTF_8));
        Files.write(extraOutputs.resolve("out.txt"), "extra-content".getBytes(StandardCharsets.UTF_8));

        Path mainJar = targetDir.resolve("demo-1.0-SNAPSHOT.jar");
        Path sourcesJar = targetDir.resolve("demo-1.0-SNAPSHOT-sources.jar");
        Files.write(mainJar, "jar-bytes".getBytes(StandardCharsets.UTF_8));
        Files.write(sourcesJar, "sources-bytes".getBytes(StandardCharsets.UTF_8));

        DefaultArtifactHandler jarHandler = new DefaultArtifactHandler("jar");
        DefaultArtifactHandler zipHandler = new DefaultArtifactHandler("zip");

        org.apache.maven.artifact.Artifact projectArtifact =
                new DefaultArtifact("org.example", "demo", "1.0-SNAPSHOT", null, "jar", null, jarHandler);
        projectArtifact.setFile(mainJar.toFile());

        org.apache.maven.artifact.Artifact sourcesArtifact =
                new DefaultArtifact("org.example", "demo", "1.0-SNAPSHOT", null, "jar", "sources", jarHandler);
        sourcesArtifact.setFile(sourcesJar.toFile());

        org.apache.maven.model.Build modelBuild = new org.apache.maven.model.Build();
        modelBuild.setDirectory(targetDir.toString());

        MavenProject project = new MavenProject();
        project.setGroupId("org.example");
        project.setArtifactId("demo");
        project.setVersion("1.0-SNAPSHOT");
        project.setPackaging("jar");
        project.setFile(tempDir.resolve("pom.xml").toFile());
        project.setBuild(modelBuild);
        project.setArtifact(projectArtifact);
        project.getAttachedArtifacts().add(sourcesArtifact);

        MavenExecutionRequest request = mock(MavenExecutionRequest.class);
        when(request.getStartTime()).thenReturn(new Date());
        when(request.getMultiModuleProjectDirectory()).thenReturn(tempDir.toFile());

        MavenSession session = mock(MavenSession.class);
        when(session.getRequest()).thenReturn(request);
        when(session.getGoals()).thenReturn(Collections.singletonList("deploy"));

        MavenProjectHelper projectHelper = mock(MavenProjectHelper.class);
        ArtifactHandlerManager artifactHandlerManager = mock(ArtifactHandlerManager.class);
        when(artifactHandlerManager.getArtifactHandler("zip")).thenReturn(zipHandler);

        DirName extraDir = new DirName();
        extraDir.setValue("extra");

        CacheConfig cacheConfig = mock(CacheConfig.class);
        when(cacheConfig.getHashFactory()).thenReturn(HashFactory.SHA256);
        when(cacheConfig.isCacheCompile()).thenReturn(true);
        when(cacheConfig.getAttachedOutputs()).thenReturn(Collections.singletonList(extraDir));
        when(cacheConfig.getExcludePatterns()).thenReturn(Collections.emptyList());
        when(cacheConfig.isSaveToRemoteFinal()).thenReturn(false);
        when(cacheConfig.isBaselineDiffEnabled()).thenReturn(false);

        LocalCacheRepository localCache = mock(LocalCacheRepository.class);
        List<File> savedInternalTempFiles = new ArrayList<>();
        List<String> savedClassifiers = new ArrayList<>();
        doAnswer(invocation -> {
                    org.apache.maven.artifact.Artifact saved = invocation.getArgument(1);
                    if (saved.getClassifier() != null) {
                        savedClassifiers.add(saved.getClassifier());
                        if (OutputType.fromClassifier(saved.getClassifier()) != OutputType.ARTIFACT) {
                            savedInternalTempFiles.add(saved.getFile());
                            assertTrue(saved.getFile().exists(), "Temp cache zip must exist while saving");
                        }
                    }
                    return null;
                })
                .when(localCache)
                .saveArtifactFile(any(CacheResult.class), any(org.apache.maven.artifact.Artifact.class));

        LifecyclePhasesHelper lifecyclePhasesHelper = mock(LifecyclePhasesHelper.class);
        when(lifecyclePhasesHelper.getCoveredPhases(any(), any())).thenReturn(Collections.singletonList("deploy"));
        Provider<LifecyclePhasesHelper> phasesHelperProvider = () -> lifecyclePhasesHelper;

        CacheControllerImpl controller = new CacheControllerImpl(
                projectHelper,
                mock(RepositorySystem.class),
                artifactHandlerManager,
                mock(XmlService.class),
                localCache,
                mock(RemoteCacheRepository.class),
                cacheConfig,
                mock(ProjectInputCalculator.class),
                mock(RestoredArtifactHandler.class),
                phasesHelperProvider);

        ProjectsInputInfo inputInfo = new ProjectsInputInfo();
        inputInfo.setChecksum("abc123");
        CacheContext context = new CacheContext(project, inputInfo, session);
        CacheResult cacheResult = CacheResult.empty(context);

        controller.save(cacheResult, Collections.emptyList(), Collections.emptyMap());

        // Internal cache zips must never be attached to MavenProject
        verify(projectHelper, never()).attachArtifact(any(), any(), any(), any());
        assertEquals(1, project.getAttachedArtifacts().size());
        assertEquals("sources", project.getAttachedArtifacts().get(0).getClassifier());

        // Internal cache zips must still be saved to cache and recorded in Build DTO
        assertTrue(savedClassifiers.contains("sources"));
        assertTrue(savedClassifiers.stream()
                .anyMatch(c -> c.startsWith(OutputType.GENERATED_SOURCE.getClassifierPrefix())));
        assertTrue(
                savedClassifiers.stream().anyMatch(c -> c.startsWith(OutputType.EXTRA_OUTPUT.getClassifierPrefix())));

        ArgumentCaptor<Build> buildCaptor = ArgumentCaptor.forClass(Build.class);
        verify(localCache).saveBuildInfo(any(CacheResult.class), buildCaptor.capture());
        List<String> dtoClassifiers = buildCaptor.getValue().getAttachedArtifacts().stream()
                .map(Artifact::getClassifier)
                .collect(Collectors.toList());
        assertTrue(dtoClassifiers.contains("sources"));
        assertTrue(dtoClassifiers.stream()
                .anyMatch(c -> c != null && c.startsWith(OutputType.GENERATED_SOURCE.getClassifierPrefix())));
        assertTrue(dtoClassifiers.stream()
                .anyMatch(c -> c != null && c.startsWith(OutputType.EXTRA_OUTPUT.getClassifierPrefix())));

        // Temporary zip files must be cleaned up after save() completes
        assertFalse(savedInternalTempFiles.isEmpty());
        for (File tempZip : savedInternalTempFiles) {
            assertFalse(tempZip.exists(), "Temporary cache zip should be deleted after save: " + tempZip);
        }
    }
}
