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

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.function.Consumer;

import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Resource;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Settings of the pom which change the build output must be in the normalized model, as it is part of the checksum.
 */
class DefaultNormalizedModelProviderTest {

    private static final Path BASEDIR = Paths.get("app").toAbsolutePath();

    @Test
    void customFinalNameIsKept() {
        assertEquals("custom", normalize(build -> build.setFinalName("custom")).getFinalName());
    }

    @Test
    void versionInFinalNameIsNormalized() {
        assertEquals(
                "app-cache-extension-version",
                normalize(build -> build.setFinalName("app-1.0")).getFinalName());
    }

    @Test
    void resourceSettingsAreKeptWithARelativeDirectory() {
        Resource resource = new Resource();
        resource.setDirectory(BASEDIR.resolveSibling("shared/resources").toString());
        resource.setTargetPath("META-INF");
        resource.setFiltering(true);

        Resource normalized =
                normalize(build -> build.addResource(resource)).getResources().get(0);

        assertEquals("META-INF", normalized.getTargetPath());
        assertTrue(normalized.isFiltering());
        assertEquals("../shared/resources", normalized.getDirectory());
    }

    @Test
    void filterFilesKeepTheirOrder() {
        Build build = normalize(it -> {
            it.addFilter(BASEDIR.resolve("second.properties").toString());
            it.addFilter("first.properties");
        });
        assertEquals(Arrays.asList("second.properties", "first.properties"), build.getFilters());
    }

    private static Build normalize(Consumer<Build> customizer) {
        Model model = new Model();
        model.setGroupId("org.example");
        model.setArtifactId("app");
        model.setVersion("1.0");
        model.setBuild(new Build());
        customizer.accept(model.getBuild());
        MavenProject project = new MavenProject(model);
        project.setFile(BASEDIR.resolve("pom.xml").toFile());
        return new DefaultNormalizedModelProvider(mock(MultiModuleSupport.class), mock(CacheConfig.class))
                .normalizedModel(project)
                .getBuild();
    }
}
