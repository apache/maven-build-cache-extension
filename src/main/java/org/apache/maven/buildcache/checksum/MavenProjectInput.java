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

import javax.annotation.Nonnull;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.commons.lang3.Strings;
import org.apache.maven.RepositoryUtils;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.ArtifactHandler;
import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.artifact.resolver.filter.ExcludesArtifactFilter;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.VersionRange;
import org.apache.maven.buildcache.CacheUtils;
import org.apache.maven.buildcache.MultiModuleSupport;
import org.apache.maven.buildcache.NormalizedModelProvider;
import org.apache.maven.buildcache.PluginScanConfig;
import org.apache.maven.buildcache.ProjectInputCalculator;
import org.apache.maven.buildcache.RemoteCacheRepository;
import org.apache.maven.buildcache.ScanConfigProperties;
import org.apache.maven.buildcache.Xpp3DomUtils;
import org.apache.maven.buildcache.checksum.exclude.ExclusionResolver;
import org.apache.maven.buildcache.hash.HashAlgorithm;
import org.apache.maven.buildcache.hash.HashChecksum;
import org.apache.maven.buildcache.xml.CacheConfig;
import org.apache.maven.buildcache.xml.DtoUtils;
import org.apache.maven.buildcache.xml.build.DigestItem;
import org.apache.maven.buildcache.xml.build.ProjectsInputInfo;
import org.apache.maven.buildcache.xml.config.Include;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Exclusion;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.Resource;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.AbstractForwardingRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.ArtifactProperties;
import org.eclipse.aether.artifact.DefaultArtifactType;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.collection.DependencyCollectionException;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.repository.LocalArtifactRequest;
import org.eclipse.aether.repository.LocalArtifactResult;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.util.graph.transformer.ConflictResolver;
import org.eclipse.aether.util.graph.visitor.PreorderNodeListGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.commons.lang3.StringUtils.defaultIfEmpty;
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.replaceEachRepeatedly;
import static org.apache.commons.lang3.StringUtils.stripToEmpty;
import static org.apache.maven.buildcache.CacheUtils.isSnapshot;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.CACHE_ENABLED_PROPERTY_NAME;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.CACHE_SKIP;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.RESTORE_GENERATED_SOURCES_PROPERTY_NAME;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.RESTORE_ON_DISK_ARTIFACTS_PROPERTY_NAME;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.SKIP_SAVE;

/**
 * MavenProjectInput
 */
public class MavenProjectInput {

    static final String INCOMPLETE_DEPENDENCY_GRAPH_MARKER = "__maven_build_cache_incomplete_dependency_graph__";

    static final String SNAPSHOT_DESCRIPTOR_KEY_PREFIX = "__maven_build_cache_snapshot_descriptor__|";

    static final String RESOLVED_DEPENDENCY_GRAPH_KEY = "__maven_build_cache_resolved_dependency_graph__";

    /**
     * Version of cache implementation. It is recommended to change to simplify remote cache maintenance
     */
    public static final String CACHE_IMPLEMENTATION_VERSION = "v1.2";

    /**
     * property name to pass glob value. The glob to be used to list directory files in plugins scanning
     */
    private static final String CACHE_INPUT_GLOB_NAME = "maven.build.cache.input.glob";
    /**
     * property name prefix to pass input files with project properties. smth like maven.build.cache.input.1 will be
     * accepted
     */
    private static final String CACHE_INPUT_NAME = "maven.build.cache.input";
    /**
     * Flag to control if we should check values from plugin configs as file system objects
     */
    private static final String CACHE_PROCESS_PLUGINS = "maven.build.cache.processPlugins";

    private static final Logger LOGGER = LoggerFactory.getLogger(MavenProjectInput.class);

    private final MavenProject project;
    private final MavenSession session;
    private final RemoteCacheRepository remoteCache;
    private final RepositorySystem repoSystem;
    private final CacheConfig config;
    private final PathIgnoringCaseComparator fileComparator;
    private final NormalizedModelProvider normalizedModelProvider;
    private final MultiModuleSupport multiModuleSupport;
    private final ProjectInputCalculator projectInputCalculator;
    private final Path baseDirPath;
    private final ArtifactHandlerManager artifactHandlerManager;
    private final boolean includeTestDependencies;

    /**
     * The project glob to use every time there is no override
     */
    private final String projectGlob;

    private final ExclusionResolver exclusionResolver;

    private final boolean processPlugins;
    private final String tmpDir;

    @SuppressWarnings("checkstyle:parameternumber")
    public MavenProjectInput(
            MavenProject project,
            NormalizedModelProvider normalizedModelProvider,
            MultiModuleSupport multiModuleSupport,
            ProjectInputCalculator projectInputCalculator,
            MavenSession session,
            CacheConfig config,
            RepositorySystem repoSystem,
            RemoteCacheRepository remoteCache,
            ArtifactHandlerManager artifactHandlerManager) {
        this(
                project,
                normalizedModelProvider,
                multiModuleSupport,
                projectInputCalculator,
                session,
                config,
                repoSystem,
                remoteCache,
                artifactHandlerManager,
                true);
    }

    @SuppressWarnings("checkstyle:parameternumber")
    public MavenProjectInput(
            MavenProject project,
            NormalizedModelProvider normalizedModelProvider,
            MultiModuleSupport multiModuleSupport,
            ProjectInputCalculator projectInputCalculator,
            MavenSession session,
            CacheConfig config,
            RepositorySystem repoSystem,
            RemoteCacheRepository remoteCache,
            ArtifactHandlerManager artifactHandlerManager,
            boolean includeTestDependencies) {
        this.project = project;
        this.normalizedModelProvider = normalizedModelProvider;
        this.multiModuleSupport = multiModuleSupport;
        this.projectInputCalculator = projectInputCalculator;
        this.session = session;
        this.config = config;
        this.baseDirPath = project.getBasedir().toPath().toAbsolutePath();
        this.repoSystem = repoSystem;
        this.remoteCache = remoteCache;
        this.includeTestDependencies = includeTestDependencies;
        Properties properties = project.getProperties();
        this.projectGlob = properties.getProperty(CACHE_INPUT_GLOB_NAME, config.getDefaultGlob());
        this.processPlugins =
                Boolean.parseBoolean(properties.getProperty(CACHE_PROCESS_PLUGINS, config.isProcessPlugins()));
        this.tmpDir = System.getProperty("java.io.tmpdir");

        this.exclusionResolver = new ExclusionResolver(project, config);

        this.fileComparator = new PathIgnoringCaseComparator();
        this.artifactHandlerManager = artifactHandlerManager;
    }

    public ProjectsInputInfo calculateChecksum() throws IOException {
        final long t0 = System.currentTimeMillis();

        final String effectivePom = getEffectivePom(normalizedModelProvider.normalizedModel(project));
        final SortedSet<Path> inputFiles = getInputFiles();
        final SortedMap<String, String> dependenciesChecksum = getMutableDependencies();
        final SortedMap<String, String> pluginDependenciesChecksum = getMutablePluginDependencies();

        final long t1 = System.currentTimeMillis();

        // hash items: effective pom + version + input files paths + input files contents + dependencies
        final int count = 1
                + (config.calculateProjectVersionChecksum() ? 1 : 0)
                + 2 * inputFiles.size()
                + dependenciesChecksum.size()
                + pluginDependenciesChecksum.size();

        final List<DigestItem> items = new ArrayList<>(count);
        final HashChecksum checksum = config.getHashFactory().createChecksum(count);

        Optional<ProjectsInputInfo> baselineHolder = Optional.empty();
        if (config.isBaselineDiffEnabled()) {
            baselineHolder =
                    remoteCache.findBaselineBuild(project).map(b -> b.getDto().getProjectsInputInfo());
        }

        if (config.calculateProjectVersionChecksum()) {
            DigestItem projectVersion = new DigestItem();
            projectVersion.setType("version");
            projectVersion.setIsText("yes");
            projectVersion.setValue(project.getVersion());
            items.add(projectVersion);

            checksum.update(project.getVersion().getBytes(StandardCharsets.UTF_8));
        }

        DigestItem effectivePomChecksum = DigestUtils.pom(checksum, effectivePom);
        items.add(effectivePomChecksum);
        final boolean compareWithBaseline = config.isBaselineDiffEnabled() && baselineHolder.isPresent();
        if (compareWithBaseline) {
            checkEffectivePomMatch(baselineHolder.get(), effectivePomChecksum);
        }

        boolean sourcesMatched = true;
        for (Path file : inputFiles) {
            DigestItem fileDigest = DigestUtils.file(checksum, baseDirPath, file);
            items.add(fileDigest);
            if (compareWithBaseline) {
                sourcesMatched &= checkItemMatchesBaseline(baselineHolder.get(), fileDigest);
            }
        }
        if (compareWithBaseline) {
            LOGGER.info("Source code: {}", sourcesMatched ? "MATCHED" : "OUT OF DATE");
        }

        boolean dependenciesMatched = true;
        for (Map.Entry<String, String> entry : dependenciesChecksum.entrySet()) {
            DigestItem dependencyDigest = DigestUtils.dependency(checksum, entry.getKey(), entry.getValue());
            items.add(dependencyDigest);
            if (compareWithBaseline) {
                dependenciesMatched &= checkItemMatchesBaseline(baselineHolder.get(), dependencyDigest);
            }
        }

        if (compareWithBaseline) {
            LOGGER.info("Dependencies: {}", dependenciesMatched ? "MATCHED" : "OUT OF DATE");
        }

        boolean pluginDependenciesMatched = true;
        for (Map.Entry<String, String> entry : pluginDependenciesChecksum.entrySet()) {
            DigestItem dependencyDigest = DigestUtils.pluginDependency(checksum, entry.getKey(), entry.getValue());
            items.add(dependencyDigest);
            if (compareWithBaseline) {
                pluginDependenciesMatched &= checkItemMatchesBaseline(baselineHolder.get(), dependencyDigest);
            }
        }

        if (compareWithBaseline) {
            LOGGER.info("Plugin dependencies: {}", pluginDependenciesMatched ? "MATCHED" : "OUT OF DATE");
        }

        final ProjectsInputInfo projectsInputInfoType = new ProjectsInputInfo();
        projectsInputInfoType.setChecksum(checksum.digest());
        projectsInputInfoType.getItems().addAll(items);

        final long t2 = System.currentTimeMillis();

        if (LOGGER.isDebugEnabled()) {
            for (DigestItem item : projectsInputInfoType.getItems()) {
                LOGGER.debug("Hash calculated, item: {}, hash: {}", item.getType(), item.getHash());
            }
        }

        LOGGER.info(
                "Project inputs calculated in {} ms. {} checksum [{}] calculated in {} ms.",
                t1 - t0,
                config.getHashFactory().getAlgorithm(),
                projectsInputInfoType.getChecksum(),
                t2 - t1);
        return projectsInputInfoType;
    }

    /**
     * Returns whether local-only dependency collection could not produce a complete mutable dependency graph.
     * Such inputs must not be used for cache lookup or save because their checksum intentionally contains only a
     * per-session marker instead of pretending that the partial graph is complete.
     */
    public static boolean hasIncompleteDependencyGraph(ProjectsInputInfo inputInfo) {
        return inputInfo.getItems().stream()
                .anyMatch(item -> "dependency".equals(item.getType())
                        && INCOMPLETE_DEPENDENCY_GRAPH_MARKER.equals(item.getValue()));
    }

    private void checkEffectivePomMatch(ProjectsInputInfo baselineBuild, DigestItem effectivePomChecksum) {
        Optional<DigestItem> pomHolder = Optional.empty();
        for (DigestItem it : baselineBuild.getItems()) {
            if (it.getType().equals("pom")) {
                pomHolder = Optional.of(it);
                break;
            }
        }

        if (pomHolder.isPresent()) {
            DigestItem pomItem = pomHolder.get();
            final boolean matches = Strings.CS.equals(pomItem.getHash(), effectivePomChecksum.getHash());
            if (!matches) {
                LOGGER.info(
                        "Mismatch in effective poms. Current: {}, remote: {}",
                        effectivePomChecksum.getHash(),
                        pomItem.getHash());
            }
            LOGGER.info("Effective pom: {}", matches ? "MATCHED" : "OUT OF DATE");
        }
    }

    private boolean checkItemMatchesBaseline(ProjectsInputInfo baselineBuild, DigestItem fileDigest) {
        Optional<DigestItem> baselineFileDigest = Optional.empty();
        for (DigestItem it : baselineBuild.getItems()) {
            if (it.getType().equals(fileDigest.getType())
                    && fileDigest.getValue().equals(it.getValue().trim())) {
                baselineFileDigest = Optional.of(it);
                break;
            }
        }

        boolean matched = false;
        if (baselineFileDigest.isPresent()) {
            String hash = baselineFileDigest.get().getHash();
            matched = Strings.CS.equals(hash, fileDigest.getHash());
            if (!matched) {
                LOGGER.info(
                        "Mismatch in {}: {}. Local hash: {}, remote: {}",
                        fileDigest.getType(),
                        fileDigest.getValue(),
                        fileDigest.getHash(),
                        hash);
            }
        } else {
            LOGGER.info("Mismatch in {}: {}. Not found in remote cache", fileDigest.getType(), fileDigest.getValue());
        }
        return matched;
    }

    /**
     * @param prototype effective model fully resolved by maven build. Do not pass here just parsed Model.
     */
    private String getEffectivePom(Model prototype) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (Writer writer = new OutputStreamWriter(output, StandardCharsets.UTF_8)) {
            new MavenXpp3Writer().write(output, prototype);
        }

        // normalize env specifics
        final String[] searchList = {baseDirPath.toString(), "\\", "windows", "linux"};
        final String[] replacementList = {"", "/", "os.classifier", "os.classifier"};

        String result = output.toString(StandardCharsets.UTF_8.name());
        result = result.replace("\r\n", "\n");
        result = result.trim();

        return replaceEachRepeatedly(result, searchList, replacementList);
    }

    private SortedSet<Path> getInputFiles() {
        long start = System.currentTimeMillis();
        HashSet<WalkKey> visitedDirs = new HashSet<>();
        ArrayList<Path> collectedFiles = new ArrayList<>();

        org.apache.maven.model.Build build = project.getBuild();

        final boolean recursive = true;
        startWalk(Paths.get(build.getSourceDirectory()), projectGlob, recursive, false, collectedFiles, visitedDirs);
        for (Resource resource : build.getResources()) {
            startWalk(Paths.get(resource.getDirectory()), projectGlob, recursive, false, collectedFiles, visitedDirs);
        }

        startWalk(
                Paths.get(build.getTestSourceDirectory()), projectGlob, recursive, false, collectedFiles, visitedDirs);
        for (Resource testResource : build.getTestResources()) {
            startWalk(
                    Paths.get(testResource.getDirectory()), projectGlob, recursive, false, collectedFiles, visitedDirs);
        }

        Properties properties = project.getProperties();
        for (String name : properties.stringPropertyNames()) {
            if (name.startsWith(CACHE_INPUT_NAME) && !CACHE_INPUT_GLOB_NAME.equals(name)) {
                String path = properties.getProperty(name);
                startWalk(Paths.get(path), projectGlob, recursive, false, collectedFiles, visitedDirs);
            }
        }

        List<Include> includes = config.getGlobalIncludePaths();
        for (Include include : includes) {
            final String path = include.getValue();
            final String glob = defaultIfEmpty(include.getGlob(), projectGlob);
            startWalk(
                    Paths.get(path),
                    glob,
                    include.isRecursive(),
                    include.isIncludeHidden(),
                    collectedFiles,
                    visitedDirs);
        }

        long walkKnownPathsFinished = System.currentTimeMillis() - start;

        LOGGER.info(
                "Scanning plugins configurations to find input files. Probing is {}",
                processPlugins
                        ? "enabled, values will be checked for presence in file system"
                        : "disabled, only tags with attribute " + CACHE_INPUT_NAME + "=\"true\" will be added");

        if (processPlugins) {
            collectFromPlugins(collectedFiles, visitedDirs);
        } else {
            LOGGER.info("Skipping check plugins scan (probing is disabled by config)");
        }

        long pluginsFinished = System.currentTimeMillis() - start - walkKnownPathsFinished;

        TreeSet<Path> sorted = new TreeSet<>(fileComparator);
        for (Path collectedFile : collectedFiles) {
            sorted.add(collectedFile.normalize().toAbsolutePath());
        }

        LOGGER.info(
                "Found {} input files. Project dir processing: {}, plugins: {} millis",
                sorted.size(),
                walkKnownPathsFinished,
                pluginsFinished);
        LOGGER.debug("Src input: {}", sorted);

        return sorted;
    }

    private Path convertToAbsolutePath(Path path) {
        Path resolvedPath = path.isAbsolute() ? path : baseDirPath.resolve(path);
        return resolvedPath.toAbsolutePath().normalize();
    }

    /**
     * entry point for directory walk
     *
     * @param includeHidden if true, hidden files and directories (see {@link #isHidden(Path)}) are not
     *                       skipped when scanning this candidate path
     */
    private void startWalk(
            Path candidate,
            String glob,
            boolean recursive,
            boolean includeHidden,
            List<Path> collectedFiles,
            Set<WalkKey> visitedDirs) {
        Path normalized = convertToAbsolutePath(candidate);
        WalkKey key = new WalkKey(normalized, glob, recursive, includeHidden);
        if (visitedDirs.contains(key) || !Files.exists(normalized)) {
            return;
        }

        if (Files.isDirectory(normalized)) {
            if (baseDirPath.startsWith(normalized)) { // requested to walk parent, can do only non recursive
                key = new WalkKey(normalized, glob, false, includeHidden);
            }
            try {
                walkDir(key, collectedFiles, visitedDirs);
                visitedDirs.add(key);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        } else {
            if (!exclusionResolver.excludesPath(normalized)) {
                LOGGER.debug("Adding: {}", normalized);
                collectedFiles.add(normalized);
            }
        }
    }

    private void collectFromPlugins(List<Path> files, HashSet<WalkKey> visitedDirs) {
        List<Plugin> plugins = project.getBuild().getPlugins();
        for (Plugin plugin : plugins) {
            PluginScanConfig scanConfig = config.getPluginDirScanConfig(plugin);

            if (scanConfig.isSkip()) {
                LOGGER.debug("Skipping plugin config scan (skip by config): {}", plugin.getArtifactId());
                continue;
            }

            Object configuration = plugin.getConfiguration();
            LOGGER.debug("Processing plugin config: {}", plugin.getArtifactId());
            if (configuration != null) {
                addInputsFromPluginConfigs(Xpp3DomUtils.getChildren(configuration), scanConfig, files, visitedDirs);
            }

            for (PluginExecution exec : plugin.getExecutions()) {
                final PluginScanConfig executionScanConfig = config.getExecutionDirScanConfig(plugin, exec);
                PluginScanConfig mergedConfig = scanConfig.mergeWith(executionScanConfig);

                if (mergedConfig.isSkip()) {
                    LOGGER.debug(
                            "Skipping plugin execution config scan (skip by config): {}, execId: {}",
                            plugin.getArtifactId(),
                            exec.getId());
                    continue;
                }

                Object execConfiguration = exec.getConfiguration();
                LOGGER.debug("Processing plugin: {}, execution: {}", plugin.getArtifactId(), exec.getId());

                if (execConfiguration != null) {
                    addInputsFromPluginConfigs(
                            Xpp3DomUtils.getChildren(execConfiguration), mergedConfig, files, visitedDirs);
                }
            }
        }
    }

    private Path walkDir(final WalkKey key, final List<Path> collectedFiles, final Set<WalkKey> visitedDirs)
            throws IOException {
        return Files.walkFileTree(key.getPath(), new SimpleFileVisitor<Path>() {

            @Override
            public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes basicFileAttributes)
                    throws IOException {
                WalkKey currentDirKey = new WalkKey(
                        path.toAbsolutePath().normalize(), key.getGlob(), key.isRecursive(), key.isIncludeHidden());
                if (!key.isIncludeHidden() && isHidden(path)) {
                    LOGGER.debug("Skipping subtree (hidden): {}", path);
                    return FileVisitResult.SKIP_SUBTREE;
                } else if (!isReadable(path)) {
                    LOGGER.debug("Skipping subtree (not readable): {}", path);
                    return FileVisitResult.SKIP_SUBTREE;
                } else if (exclusionResolver.excludesPath(path)) {
                    LOGGER.debug("Skipping subtree (blacklisted): {}", path);
                    return FileVisitResult.SKIP_SUBTREE;
                } else if (visitedDirs.contains(currentDirKey)) {
                    LOGGER.debug("Skipping subtree (visited): {}", path);
                    return FileVisitResult.SKIP_SUBTREE;
                }

                walkDirectoryFiles(
                        path, collectedFiles, key.getGlob(), key.isIncludeHidden(), exclusionResolver::excludesPath);

                if (!key.isRecursive()) {
                    LOGGER.debug("Skipping subtree (non recursive): {}", path);
                    return FileVisitResult.SKIP_SUBTREE;
                }

                LOGGER.debug("Visiting subtree: {}", path);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path path, IOException exc) throws IOException {
                LOGGER.debug("Skipping subtree (exception: {}): {}", exc, path);
                return FileVisitResult.SKIP_SUBTREE;
            }
        });
    }

    private void addInputsFromPluginConfigs(
            Object[] configurationChildren,
            PluginScanConfig scanConfig,
            List<Path> files,
            HashSet<WalkKey> visitedDirs) {
        if (configurationChildren == null) {
            return;
        }

        for (Object configChild : configurationChildren) {
            String tagName = Xpp3DomUtils.getName(configChild);
            String tagValue = Xpp3DomUtils.getValue(configChild);

            if (!scanConfig.accept(tagName)) {
                LOGGER.debug("Skipping property (scan config)): {}, value: {}", tagName, stripToEmpty(tagValue));
                continue;
            }

            LOGGER.debug("Checking xml tag. Tag: {}, value: {}", tagName, stripToEmpty(tagValue));

            addInputsFromPluginConfigs(Xpp3DomUtils.getChildren(configChild), scanConfig, files, visitedDirs);

            final ScanConfigProperties propertyConfig = scanConfig.getTagScanProperties(tagName);
            final String glob = defaultIfEmpty(propertyConfig.getGlob(), projectGlob);
            if ("true".equals(Xpp3DomUtils.getAttribute(configChild, CACHE_INPUT_NAME))) {
                LOGGER.info(
                        "Found tag marked with {} attribute. Tag: {}, value: {}", CACHE_INPUT_NAME, tagName, tagValue);
                startWalk(Paths.get(tagValue), glob, propertyConfig.isRecursive(), false, files, visitedDirs);
            } else {
                final Path candidate = getPathOrNull(tagValue);
                if (candidate != null) {
                    startWalk(candidate, glob, propertyConfig.isRecursive(), false, files, visitedDirs);
                    if ("descriptorRef"
                            .equals(tagName)) { // hardcoded logic for assembly plugin which could reference files
                        // omitting .xml suffix
                        startWalk(
                                Paths.get(tagValue + ".xml"),
                                glob,
                                propertyConfig.isRecursive(),
                                false,
                                files,
                                visitedDirs);
                    }
                }
            }
        }
    }

    private Path getPathOrNull(String text) {
        // small optimization to not probe not-paths
        if (isBlank(text)) {
            // do not even bother logging about blank/null values
        } else if (Strings.CI.equalsAny(text, "true", "false", "utf-8", "null", "\\") // common values
                || Strings.CS.contains(text, "*") // tag value is a glob or regex - unclear how to process
                || (Strings.CS.contains(text, ":") && !Strings.CS.contains(text, ":\\")) // artifactId
                || Strings.CS.startsWithAny(text, "com.", "org.", "io.", "java.", "javax.") // java packages
                || Strings.CS.startsWithAny(text, "${env.") // env variables in maven notation
                || Strings.CS.startsWithAny(
                        text,
                        "http:",
                        "https:",
                        "scm:",
                        "ssh:",
                        "git:",
                        "svn:",
                        "cp:",
                        "classpath:")) // urls identified by common protocols
        {
            LOGGER.debug("Skipping directory (blacklisted literal): {}", text);
        } else if (Strings.CS.startsWithAny(text, tmpDir)) // tmp dir
        {
            LOGGER.debug("Skipping directory (temp dir): {}", text);
        } else {
            try {
                return Paths.get(text);
            } catch (Exception ignore) {
                LOGGER.debug("Skipping directory (invalid path): {}", text);
            }
        }
        return null;
    }

    static void walkDirectoryFiles(
            Path dir, List<Path> collectedFiles, String glob, boolean includeHidden, Predicate<Path> mustBeSkipped) {
        if (!Files.isDirectory(dir)) {
            return;
        }

        try {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, glob)) {
                for (Path entry : stream) {
                    if (mustBeSkipped.test(entry)) {
                        continue;
                    }
                    File file = entry.toFile();
                    if (file.isFile() && (includeHidden || !isHidden(entry)) && isReadable(entry)) {
                        collectedFiles.add(entry);
                    }
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Cannot process directory: " + dir, e);
        }
    }

    private static boolean isHidden(Path entry) throws IOException {
        return Files.isHidden(entry) || entry.toFile().getName().startsWith(".");
    }

    private static boolean isReadable(Path entry) throws IOException {
        return Files.isReadable(entry);
    }

    private SortedMap<String, String> getMutableDependencies() throws IOException {
        List<Dependency> relevantDependencies = project.getDependencies().stream()
                .filter(this::isRelevantDependency)
                .collect(Collectors.toList());
        SortedMap<String, String> hashes = getMutableDependenciesHashes("", relevantDependencies);
        if (project.getDependencies().isEmpty()) {
            return hashes;
        }

        // Collect locally available descriptors for direct external roots, including immutable roots: a release
        // can depend on a mutable snapshot. Cache lookup must not trigger remote resolution. If the complete graph
        // is not available locally, mark the input as non-cacheable rather than constructing a partial key.
        // Dependency management, exclusions, and scope mediation still come from Resolver's graph.
        RepositorySystemSession repositorySession = session.getRepositorySession();
        RepositorySystemSession localOnlySession = localOnly(repositorySession);
        CollectRequest request = new CollectRequest();
        request.setRepositories(project.getRemoteProjectRepositories());
        boolean hasExternalRoot = false;
        for (Dependency dependency : relevantDependencies) {
            if (Artifact.SCOPE_SYSTEM.equals(dependency.getScope())
                    || tryResolveDependencyProject(dependency).isPresent()) {
                continue;
            }
            request.addDependency(
                    RepositoryUtils.toDependency(dependency, repositorySession.getArtifactTypeRegistry()));
            hasExternalRoot = true;
        }
        if (!hasExternalRoot) {
            return hashes;
        }
        if (project.getDependencyManagement() != null) {
            for (Dependency dependency : project.getDependencyManagement().getDependencies()) {
                request.addManagedDependency(
                        RepositoryUtils.toDependency(dependency, repositorySession.getArtifactTypeRegistry()));
            }
        }
        try {
            DependencyNode dependencyGraph =
                    repoSystem.collectDependencies(localOnlySession, request).getRoot();
            if (dependencyGraph == null) {
                markIncompleteDependencyGraph(hashes);
                return hashes;
            }
            hashes.put(RESOLVED_DEPENDENCY_GRAPH_KEY, selectedDependencyGraphHash(dependencyGraph));
            PreorderNodeListGenerator nodes = new PreorderNodeListGenerator();
            dependencyGraph.accept(nodes);
            for (DependencyNode node : nodes.getNodes()) {
                if (node.getDependency() == null
                        || (!includeTestDependencies
                                && Artifact.SCOPE_TEST.equals(
                                        node.getDependency().getScope()))
                        || node.getData().get(ConflictResolver.NODE_DATA_WINNER) != null) {
                    continue;
                }
                org.eclipse.aether.artifact.Artifact artifact = node.getArtifact();
                if (artifact == null || !artifact.isSnapshot()) {
                    continue;
                }
                String key = KeyUtils.getVersionlessArtifactKey(RepositoryUtils.toArtifact(artifact));
                Optional<MavenProject> reactorProject = multiModuleSupport.tryToResolveProject(
                        artifact.getGroupId(), artifact.getArtifactId(), artifact.getBaseVersion());
                if (reactorProject.isPresent()) {
                    if (!hashes.containsKey(key)) {
                        ProjectsInputInfo reactorInput = projectInputCalculator.calculateInput(
                                reactorProject.get(), includeTestDependencies || isTestArtifact(artifact));
                        hashes.put(key, reactorInput.getChecksum());
                        if (hasIncompleteDependencyGraph(reactorInput)) {
                            markIncompleteDependencyGraph(hashes);
                        }
                    }
                } else {
                    if (!hashes.containsKey(key)) {
                        addLocalArtifactHash(hashes, key, artifact, localOnlySession);
                    }
                    org.eclipse.aether.artifact.Artifact descriptor = new org.eclipse.aether.artifact.DefaultArtifact(
                            artifact.getGroupId(), artifact.getArtifactId(), "", "pom", artifact.getBaseVersion());
                    addLocalArtifactHash(hashes, SNAPSHOT_DESCRIPTOR_KEY_PREFIX + key, descriptor, localOnlySession);
                }
            }
        } catch (DependencyCollectionException e) {
            LOGGER.debug(
                    "Disabling cache for {} because the transitive snapshot graph is not locally available: {}",
                    project.getId(),
                    e.getMessage());
            markIncompleteDependencyGraph(hashes);
        }
        return hashes;
    }

    private String selectedDependencyGraphHash(DependencyNode root) {
        StringBuilder graph = new StringBuilder("selected-dependency-graph-v1;");
        Deque<DependencyGraphFrame> stack = new ArrayDeque<>();
        Set<DependencyNode> activePath = Collections.newSetFromMap(new IdentityHashMap<DependencyNode, Boolean>());
        activePath.add(root);
        stack.push(new DependencyGraphFrame(root));
        while (!stack.isEmpty()) {
            DependencyGraphFrame frame = stack.peek();
            if (frame.nextChild >= frame.children.size()) {
                stack.pop();
                activePath.remove(frame.node);
                if (frame.node != root) {
                    graph.append('E');
                }
                continue;
            }

            DependencyNode child = frame.children.get(frame.nextChild++);
            if (!isSelectedDependencyNode(child)) {
                continue;
            }
            org.eclipse.aether.graph.Dependency dependency = child.getDependency();
            org.eclipse.aether.artifact.Artifact artifact = child.getArtifact();
            graph.append('N');
            appendGraphField(graph, artifact.getGroupId());
            appendGraphField(graph, artifact.getArtifactId());
            appendGraphField(graph, artifact.getExtension());
            appendGraphField(graph, artifact.getClassifier());
            appendGraphField(graph, artifact.getVersion());
            appendGraphField(graph, artifact.getBaseVersion());
            appendGraphField(graph, artifact.getProperty(ArtifactProperties.TYPE, null));
            appendGraphField(graph, dependency.getScope());
            appendGraphField(graph, Boolean.toString(dependency.isOptional()));
            if (!activePath.add(child)) {
                graph.append("CE");
                continue;
            }
            stack.push(new DependencyGraphFrame(child));
        }
        return config.getHashFactory().createAlgorithm().hash(graph.toString().getBytes(StandardCharsets.UTF_8));
    }

    private boolean isSelectedDependencyNode(DependencyNode node) {
        return node != null
                && node.getDependency() != null
                && node.getArtifact() != null
                && (includeTestDependencies
                        || !Artifact.SCOPE_TEST.equals(node.getDependency().getScope()))
                && node.getData().get(ConflictResolver.NODE_DATA_WINNER) == null;
    }

    private static void appendGraphField(StringBuilder graph, String value) {
        if (value == null) {
            graph.append("-1:");
        } else {
            graph.append(value.length()).append(':').append(value);
        }
        graph.append(';');
    }

    private static final class DependencyGraphFrame {
        private final DependencyNode node;
        private final List<DependencyNode> children;
        private int nextChild;

        private DependencyGraphFrame(DependencyNode node) {
            this.node = node;
            this.children = node.getChildren();
        }
    }

    private void addLocalArtifactHash(
            SortedMap<String, String> hashes,
            String key,
            org.eclipse.aether.artifact.Artifact artifact,
            RepositorySystemSession localOnlySession)
            throws IOException {
        if (hashes.containsKey(key)) {
            return;
        }
        LocalArtifactResult localArtifact = session.getRepositorySession()
                .getLocalRepositoryManager()
                .find(
                        localOnlySession,
                        new LocalArtifactRequest(artifact, project.getRemoteProjectRepositories(), null));
        if (localArtifact.isAvailable() && localArtifact.getFile() != null) {
            hashes.put(
                    key,
                    config.getHashFactory()
                            .createAlgorithm()
                            .hash(localArtifact.getFile().toPath()));
        } else {
            markIncompleteDependencyGraph(hashes);
        }
    }

    private boolean isRelevantDependency(Dependency dependency) {
        return includeTestDependencies || !Artifact.SCOPE_TEST.equals(dependency.getScope());
    }

    private static void markIncompleteDependencyGraph(SortedMap<String, String> hashes) {
        // A random value is defense in depth for callers that do not honor hasIncompleteDependencyGraph(): an
        // incomplete key cannot match an entry written by another Maven session.
        hashes.putIfAbsent(INCOMPLETE_DEPENDENCY_GRAPH_MARKER, UUID.randomUUID().toString());
    }

    private static boolean isTestArtifact(Dependency dependency) {
        return "test-jar".equals(dependency.getType()) || isTestArtifact(dependency.getClassifier());
    }

    private static boolean isTestArtifact(org.eclipse.aether.artifact.Artifact artifact) {
        return "test-jar".equals(artifact.getProperty(ArtifactProperties.TYPE, null))
                || isTestArtifact(artifact.getClassifier());
    }

    private static boolean isTestArtifact(String classifier) {
        return "tests".equals(classifier);
    }

    private static RepositorySystemSession localOnly(final RepositorySystemSession session) {
        return new AbstractForwardingRepositorySystemSession() {
            @Override
            protected RepositorySystemSession getSession() {
                return session;
            }

            @Override
            public boolean isOffline() {
                return true;
            }
        };
    }

    private SortedMap<String, String> getMutablePluginDependencies() throws IOException {
        Map<String, AtomicInteger> keyPrefixOccurrenceIndex = new HashMap<>();
        SortedMap<String, String> fullMap = new TreeMap<>();
        for (Plugin plugin : project.getBuildPlugins()) {
            if (config.isPluginDependenciesExcluded(plugin)) {
                continue;
            }

            String rawKeyPrefix = KeyUtils.getVersionlessArtifactKey(createPluginArtifact(plugin));
            int occurrenceIndex = keyPrefixOccurrenceIndex
                    .computeIfAbsent(rawKeyPrefix, k -> new AtomicInteger())
                    .getAndIncrement();
            fullMap.putAll(
                    getMutableDependenciesHashes(rawKeyPrefix + "|" + occurrenceIndex + "|", plugin.getDependencies()));
        }
        return fullMap;
    }

    public Artifact createPluginArtifact(Plugin plugin) {

        VersionRange versionRange;
        try {
            versionRange = VersionRange.createFromVersionSpec(plugin.getVersion());
        } catch (InvalidVersionSpecificationException e) {
            LOGGER.error(
                    String.format(
                            "Invalid version specification '%s' creating plugin artifact '%s'.",
                            plugin.getVersion(), plugin),
                    e);
            // should not happen here
            throw new RuntimeException(e);
        }

        return createArtifact(
                plugin.getGroupId(),
                plugin.getArtifactId(),
                versionRange,
                "maven-plugin",
                null,
                Artifact.SCOPE_RUNTIME,
                null,
                false);
    }
    // CHECKSTYLE_OFF: ParameterNumber
    private Artifact createArtifact(
            String groupId,
            String artifactId,
            VersionRange versionRange,
            String type,
            String classifier,
            String scope,
            String inheritedScope,
            boolean optional) {
        // CHECKSTYLE_OFF: ParameterNumber
        String desiredScope = Artifact.SCOPE_RUNTIME;

        if (inheritedScope == null) {
            desiredScope = scope;
        } else if (Artifact.SCOPE_TEST.equals(scope) || Artifact.SCOPE_PROVIDED.equals(scope)) {
            return null;
        } else if (Artifact.SCOPE_COMPILE.equals(scope) && Artifact.SCOPE_COMPILE.equals(inheritedScope)) {
            // added to retain compile artifactScope. Remove if you want compile inherited as runtime
            desiredScope = Artifact.SCOPE_COMPILE;
        }

        if (Artifact.SCOPE_TEST.equals(inheritedScope)) {
            desiredScope = Artifact.SCOPE_TEST;
        }

        if (Artifact.SCOPE_PROVIDED.equals(inheritedScope)) {
            desiredScope = Artifact.SCOPE_PROVIDED;
        }

        if (Artifact.SCOPE_SYSTEM.equals(scope)) {
            // system scopes come through unchanged...
            desiredScope = Artifact.SCOPE_SYSTEM;
        }
        ArtifactHandler handler = artifactHandlerManager.getArtifactHandler(type);

        return new DefaultArtifact(
                groupId, artifactId, versionRange, desiredScope, type, classifier, handler, optional);
    }

    public Artifact createDependencyArtifact(Dependency d) {
        VersionRange versionRange;
        try {
            versionRange = VersionRange.createFromVersionSpec(d.getVersion());
        } catch (InvalidVersionSpecificationException e) {
            LOGGER.error(
                    String.format(
                            "Invalid version specification '%s' creating dependency artifact '%s'.", d.getVersion(), d),
                    e);
            // should not happen here ?
            throw new RuntimeException(e);
        }

        Artifact artifact = createArtifact(
                d.getGroupId(),
                d.getArtifactId(),
                versionRange,
                d.getType(),
                d.getClassifier(),
                d.getScope(),
                null,
                d.isOptional());

        if (Artifact.SCOPE_SYSTEM.equals(d.getScope()) && d.getSystemPath() != null) {
            artifact.setFile(new File(d.getSystemPath()));
        }

        if (!d.getExclusions().isEmpty()) {
            List<String> exclusions = new ArrayList<>();

            for (Exclusion exclusion : d.getExclusions()) {
                exclusions.add(exclusion.getGroupId() + ':' + exclusion.getArtifactId());
            }

            artifact.setDependencyFilter(new ExcludesArtifactFilter(exclusions));
        }

        return artifact;
    }

    private SortedMap<String, String> getMutableDependenciesHashes(String keyPrefix, List<Dependency> dependencies)
            throws IOException {
        SortedMap<String, String> result = new TreeMap<>();

        for (Dependency dependency : dependencies) {

            if (CacheUtils.isPom(dependency)) {
                // The POM artifact itself does not contribute classpath bytes, but its transitive mutable
                // dependencies do. External POM roots are traversed by Resolver below; for reactor POMs copy
                // their dependency inputs without adding a meaningless hash for the POM artifact itself.
                Optional<MavenProject> reactorPom = tryResolveDependencyProject(dependency);
                if (reactorPom.isPresent()) {
                    ProjectsInputInfo reactorInput = projectInputCalculator.calculateInput(
                            reactorPom.get(), includeTestDependencies || isTestArtifact(dependency));
                    String reactorPomPrefix =
                            keyPrefix + KeyUtils.getVersionlessArtifactKey(createDependencyArtifact(dependency)) + "|";
                    // A reactor POM can change the consumer's resolved graph without contributing mutable child
                    // artifacts (for example, by replacing one release dependency with another). Keep its complete
                    // project checksum so those effective-model changes cannot reuse a stale consumer cache entry.
                    result.put(reactorPomPrefix + "project", reactorInput.getChecksum());
                    for (DigestItem item : reactorInput.getItems()) {
                        if ("dependency".equals(item.getType())) {
                            // Keep these fallback inputs distinct from artifacts selected by the
                            // consumer's Resolver graph. Otherwise a reactor POM dependency can
                            // suppress the hash of a differently mediated external SNAPSHOT.
                            result.put(reactorPomPrefix + item.getValue(), item.getHash());
                        }
                    }
                    if (hasIncompleteDependencyGraph(reactorInput)) {
                        markIncompleteDependencyGraph(result);
                    }
                }
                continue;
            }

            final String versionSpec = dependency.getVersion();

            // saved to index by the end of dependency build
            MavenProject dependencyProject =
                    tryResolveDependencyProject(dependency).orElse(null);

            boolean isSnapshot = isSnapshot(versionSpec);
            if (dependencyProject == null && !isSnapshot) {
                // external immutable dependency, should skip
                continue;
            }
            String projectHash;
            if (dependencyProject != null) // part of multi module
            {
                ProjectsInputInfo reactorInput = projectInputCalculator.calculateInput(
                        dependencyProject, includeTestDependencies || isTestArtifact(dependency));
                projectHash = reactorInput.getChecksum();
                if (hasIncompleteDependencyGraph(reactorInput)) {
                    markIncompleteDependencyGraph(result);
                }
            } else // this is a snapshot dependency
            {
                try {
                    DigestItem resolved = resolveArtifact(dependency);
                    projectHash = resolved.getHash();
                } catch (ArtifactResolutionException | InvalidVersionSpecificationException e) {
                    throw new IOException(e);
                }
            }
            result.put(
                    keyPrefix + KeyUtils.getVersionlessArtifactKey(createDependencyArtifact(dependency)), projectHash);
        }
        return result;
    }

    @Nonnull
    private DigestItem resolveArtifact(final Dependency dependency)
            throws IOException, ArtifactResolutionException, InvalidVersionSpecificationException {

        // system-scoped dependencies are local files (systemPath) and must NOT be resolved via Aether.
        if (Artifact.SCOPE_SYSTEM.equals(dependency.getScope()) && dependency.getSystemPath() != null) {
            final Path systemPath = Paths.get(dependency.getSystemPath()).normalize();
            if (!Files.exists(systemPath)) {
                throw new DependencyNotResolvedException(
                        "System dependency file does not exist: " + systemPath + " for dependency: " + dependency);
            }
            final HashAlgorithm algorithm = config.getHashFactory().createAlgorithm();
            final String hash = algorithm.hash(systemPath);
            final Artifact artifact = createDependencyArtifact(dependency);
            return DtoUtils.createDigestedFile(artifact, hash);
        }

        // Maven 3.x ArtifactHandlerManager NEVER returns null
        ArtifactHandler handler = artifactHandlerManager.getArtifactHandler(dependency.getType());
        org.eclipse.aether.artifact.Artifact dependencyArtifact = new org.eclipse.aether.artifact.DefaultArtifact(
                dependency.getGroupId(),
                dependency.getArtifactId(),
                dependency.getClassifier() == null // dependency wins
                        ? handler.getClassifier()
                        : dependency.getClassifier(),
                handler.getExtension(),
                dependency.getVersion(),
                new DefaultArtifactType(dependency.getType()));
        ArtifactRequest artifactRequest = new ArtifactRequest().setArtifact(dependencyArtifact);
        artifactRequest.setRepositories(project.getRemoteProjectRepositories());

        ArtifactResult result = repoSystem.resolveArtifact(session.getRepositorySession(), artifactRequest);

        if (!result.isResolved()) {
            throw new DependencyNotResolvedException("Cannot resolve in-project dependency: " + dependencyArtifact);
        }

        if (result.isMissing()) {
            throw new DependencyNotResolvedException("Cannot resolve missing artifact: " + dependencyArtifact);
        }

        org.eclipse.aether.artifact.Artifact resolved = result.getArtifact();

        Artifact artifact = createArtifact(
                resolved.getGroupId(),
                resolved.getArtifactId(),
                VersionRange.createFromVersionSpec(resolved.getVersion()),
                dependency.getType(),
                resolved.getClassifier(),
                dependency.getType(),
                dependency.getScope(),
                false);

        final HashAlgorithm algorithm = config.getHashFactory().createAlgorithm();
        final String hash = algorithm.hash(resolved.getFile().toPath());
        return DtoUtils.createDigestedFile(artifact, hash);
    }

    private static boolean isDynamicVersion(String versionSpec) {
        if (versionSpec == null) {
            return true;
        }
        if ("LATEST".equals(versionSpec) || "RELEASE".equals(versionSpec)) {
            return true;
        }
        // Maven version ranges: [1.0,2.0), (1.0,), etc.
        return versionSpec.startsWith("[") || versionSpec.startsWith("(") || versionSpec.contains(",");
    }

    private Optional<MavenProject> tryResolveDependencyProject(Dependency dependency) {
        String versionSpec = dependency.getVersion();
        Optional<MavenProject> projectMatch = versionSpec == null
                ? Optional.empty()
                : multiModuleSupport.tryToResolveProject(
                        dependency.getGroupId(), dependency.getArtifactId(), versionSpec);
        // For dynamic versions (LATEST/RELEASE/ranges), reactor artifacts can be part of the build but cannot be
        // resolved yet from the workspace (not built), so Aether may try remote download. Match the reactor by GA.
        return projectMatch.isPresent() || !isDynamicVersion(versionSpec)
                ? projectMatch
                : tryResolveReactorProjectByGA(dependency);
    }

    private Optional<MavenProject> tryResolveReactorProjectByGA(Dependency dependency) {
        final List<MavenProject> projects = session.getAllProjects();
        if (projects == null || projects.isEmpty()) {
            return Optional.empty();
        }

        final String groupId = dependency.getGroupId();
        final String artifactId = dependency.getArtifactId();
        final String versionSpec = dependency.getVersion();

        for (MavenProject candidate : projects) {
            if (!Objects.equals(groupId, candidate.getGroupId())
                    || !Objects.equals(artifactId, candidate.getArtifactId())) {
                continue;
            }

            // For null/LATEST/RELEASE, accept the reactor module directly.
            if (versionSpec == null || "LATEST".equals(versionSpec) || "RELEASE".equals(versionSpec)) {
                return Optional.of(candidate);
            }

            // For ranges, only accept if reactor version fits the range.
            if (versionSpec.startsWith("[") || versionSpec.startsWith("(") || versionSpec.contains(",")) {
                try {
                    VersionRange range = VersionRange.createFromVersionSpec(versionSpec);
                    if (range.containsVersion(new DefaultArtifactVersion(candidate.getVersion()))) {
                        return Optional.of(candidate);
                    }
                } catch (InvalidVersionSpecificationException e) {
                    // If the spec is not parseable as range, don't guess.
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Sorts paths ignoring the case first, then by case.
     */
    public static class PathIgnoringCaseComparator implements Comparator<Path> {

        @Override
        public int compare(Path f1, Path f2) {
            String s1 = f1.toAbsolutePath().toString();
            String s2 = f2.toAbsolutePath().toString();
            if (File.separator.equals("\\")) {
                s1 = s1.replaceAll("\\\\", "/");
                s2 = s2.replaceAll("\\\\", "/");
            }
            int result = s1.compareToIgnoreCase(s2);
            // Foo.txt and foo.txt can be two different files
            return result != 0 ? result : s1.compareTo(s2);
        }
    }

    /**
     * Skip lookup on a per-project level via a property to force module rebuild
     * e.g.{@code <maven.build.cache.skipCache>true<maven.build.cache.skipCache/>}
     * @param project
     * @return
     */
    public static boolean isSkipCache(MavenProject project) {
        return Boolean.parseBoolean(project.getProperties().getProperty(CACHE_SKIP, "false"));
    }

    /**
     * Allow skipping generated sources restoration on a per-project level via a property (which defaults to true)
     * e.g. {@code <maven.build.cache.restoreGeneratedSources>false<maven.build.cache.restoreGeneratedSources/>}.
     *
     * @param  project
     * @return
     */
    public static boolean isRestoreGeneratedSources(MavenProject project) {
        return Boolean.parseBoolean(
                project.getProperties().getProperty(RESTORE_GENERATED_SOURCES_PROPERTY_NAME, "true"));
    }

    /**
     * Allow skipping artifacts restoration on a per-project level via a property (which defaults to true)
     * e.g. {@code <maven.build.cache.restoreOnDiskArtifacts>false<maven.build.cache.restoreOnDiskArtifacts/>}.
     *
     * @param  project
     * @return
     */
    public static boolean isRestoreOnDiskArtifacts(MavenProject project) {
        return Boolean.parseBoolean(
                project.getProperties().getProperty(RESTORE_ON_DISK_ARTIFACTS_PROPERTY_NAME, "true"));
    }

    /**
     * Allow disabling caching entirely on a per-project level via a property - both artifact lookup and upload
     * Defaults to false
     * {@code <maven.build.cache.enabled>false<maven.build.cache.enabled/>}
     * @param project
     * @return
     */
    public static boolean isCacheDisabled(MavenProject project) {
        return !Boolean.parseBoolean(project.getProperties().getProperty(CACHE_ENABLED_PROPERTY_NAME, "true"));
    }

    /**
     * Skip cache saving on a per-project level via a property.
     * Defaults to false.
     * {@code <maven.build.cache.skipSave>true<maven.build.cache.skipSave/>}
     * @param project current project
     * @return true if saving should be skipped for this project
     */
    public static boolean isSkipSave(MavenProject project) {
        return Boolean.parseBoolean(project.getProperties().getProperty(SKIP_SAVE, "false"));
    }
}
