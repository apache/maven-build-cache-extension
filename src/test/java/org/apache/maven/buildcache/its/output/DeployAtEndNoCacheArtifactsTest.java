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
package org.apache.maven.buildcache.its.output;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.maven.buildcache.its.CacheITUtils;
import org.apache.maven.buildcache.its.MavenSetup;
import org.apache.maven.buildcache.its.ReferenceProjectBootstrap;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

/**
 * Verifies that internal build-cache zip archives ({@code mvn-cache-ext-extra-output-*.zip} and
 * {@code mvn-cache-ext-generated-source-*.zip}) are not attached to {@code MavenProject} and
 * therefore are never published by {@code maven-deploy-plugin} when {@code deployAtEnd=true}
 * (Issue #602).
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class DeployAtEndNoCacheArtifactsTest {

    @BeforeAll
    static void setUpMaven() throws Exception {
        MavenSetup.configureMavenHome();
    }

    @Test
    void deployAtEndDoesNotPublishInternalCacheZips() throws Exception {
        Path p02 = Paths.get("src/test/projects/reference-test-projects/p02-local-parent-inherit")
                .toAbsolutePath();
        Verifier verifier = ReferenceProjectBootstrap.prepareProject(p02, "DeployAtEndNoCacheArtifactsTest");
        verifier.setAutoclean(false);

        CacheITUtils.patchCacheConfig(verifier.getBasedir(), "</configuration>", """
            <attachedOutputs>
                <dirNames>
                    <dirName>.</dirName>
                </dirNames>
            </attachedOutputs>
        </configuration>
        """.stripTrailing());

        CacheITUtils.patchCacheConfig(verifier.getBasedir(), "</cache>", """
            <executionControl>
                <runAlways>
                    <goalsLists>
                        <goalsList artifactId="maven-deploy-plugin">
                            <goals>
                                <goal>deploy</goal>
                            </goals>
                        </goalsList>
                    </goalsLists>
                </runAlways>
            </executionControl>
        </cache>
        """);

        Path workParent = Paths.get(verifier.getBasedir()).getParent();
        Path deployRepo1 = workParent.resolve("deploy-repo-cold");
        Path deployRepo2 = workParent.resolve("deploy-repo-warm");

        // Build 1: cold cache — save() creates internal extra-output zips while deployAtEnd defers deployment
        verifier.setLogFileName("../log-1.txt");
        verifier.setSystemProperty("deployAtEnd", "true");
        verifier.setSystemProperty("altDeploymentRepository", "local-test::" + deployRepo1.toUri());
        verifier.executeGoals(Arrays.asList("clean", "deploy"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);

        assertDeployedWithoutInternalCacheZips(deployRepo1);

        // Build 2: warm cache — restore from cache and deployAtEnd again
        verifier.setSystemProperty("altDeploymentRepository", "local-test::" + deployRepo2.toUri());
        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoals(Arrays.asList("clean", "deploy"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(CacheITUtils.CACHE_HIT);

        assertDeployedWithoutInternalCacheZips(deployRepo2);
    }

    private static void assertDeployedWithoutInternalCacheZips(Path deployRepo) throws Exception {
        Assertions.assertTrue(Files.isDirectory(deployRepo), "Deploy repository should exist: " + deployRepo);
        List<Path> deployedFiles;
        try (Stream<Path> walk = Files.walk(deployRepo)) {
            deployedFiles = walk.filter(Files::isRegularFile).collect(Collectors.toList());
        }

        Assertions.assertTrue(
                deployedFiles.stream().anyMatch(p -> p.getFileName().toString().endsWith(".jar")),
                "Expected module JARs to be deployed to " + deployRepo);

        List<Path> leakedCacheZips = deployedFiles.stream()
                .filter(p -> p.getFileName().toString().contains("mvn-cache-ext"))
                .collect(Collectors.toList());
        Assertions.assertTrue(
                leakedCacheZips.isEmpty(),
                "Internal build-cache zips must not be deployed when deployAtEnd=true, found: " + leakedCacheZips);
    }
}
