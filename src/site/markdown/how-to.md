<!---
 Licensed to the Apache Software Foundation (ASF) under one or more
 contributor license agreements.  See the NOTICE file distributed with
 this work for additional information regarding copyright ownership.
 The ASF licenses this file to You under the Apache License, Version 2.0
 (the "License"); you may not use this file except in compliance with
 the License.  You may obtain a copy of the License at

      http://www.apache.org/licenses/LICENSE-2.0

 Unless required by applicable law or agreed to in writing, software
 distributed under the License is distributed on an "AS IS" BASIS,
 WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 See the License for the specific language governing permissions and
 limitations under the License.
-->

## Overview

Cache configuration provides you additional control over the build-cache extension behavior. Follow it step-by-step to
understand how it works, and figure out an optimal config

### Minimal config

```xml
<?xml version="1.0" encoding="UTF-8" ?>
<cache xmlns="http://maven.apache.org/BUILD-CACHE-CONFIG/1.2.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
       xsi:schemaLocation="http://maven.apache.org/BUILD-CACHE-CONFIG/1.2.0 https://maven.apache.org/xsd/build-cache-config-1.2.0.xsd">

    <configuration>
        <enabled>true</enabled>
        <!-- XX is the default and fastest algorithm. See performance.html for all available algorithms. -->
        <hashAlgorithm>XX</hashAlgorithm>
    </configuration>

    <input>
        <global>
            <glob>{*.java,*.xml,*.properties}</glob>
        </global>
    </input>
</cache>
```

### Enabling remote cache

Just add `<remote>` section under `<configuration>`

```xml

<configuration>
    <enabled>true</enabled>
    <hashAlgorithm>XX</hashAlgorithm>
    <remote>
        <url>https://yourserver:port</url>
    </remote>
</configuration>
```

### Adding more file types to input

Add all the project-specific source code files in `<glob>`. Scala, in this case:

```xml

<input>
    <global>
        <glob>{*.java,*.xml,*.properties,*.scala}</glob>
    </global>
</input>
```

### Adding source directory for bespoke project layouts

In most cases, the build-cache extension automatically recognizes directories by introspecting the build. When it is not
enough, adding additional directories with `<include>` is possible. Also, you can filter out undesirable dirs and files
by using exclude tag.

```xml

<input>
    <global>
        <glob>{*.java,*.xml,*.properties,*.scala}</glob>
        <includes>
            <include>importantdir/</include>
        </includes>
        <excludes>
            <exclude>tempfile.out</exclude>
        </excludes>
    </global>
</input>
```

### Plugin property is environment-specific and yields different cache keys in different environments

Consider to exclude env specific properties:

```xml

<input>
    <global>
        ...
    </global>
    <plugins>
        <plugin artifactId="maven-surefire-plugin">
            <effectivePom>
                <excludeProperties>
                    <excludeProperty>argLine</excludeProperty>
                </excludeProperties>
            </effectivePom>
        </plugin>
    </plugins>
</input>
```

Implications - builds with different `argLine` will have an identical key. Validate that it is acceptable in terms of
artifact equivalency.

### Plugin property points to a directory where only a subset of files is relevant

If the plugin configuration property points to `somedir`, it will be scanned with the default glob. You can tweak it
with custom
processing rule

```xml

<input>
    <global>
        ...
    </global>
    <plugins>
        <plugin artifactId="protoc-maven-plugin">
            <dirScan mode="auto">
                <!--<protoBaseDirectory>${basedir}/..</protoBaseDirectory>-->
                <tagScanConfigs>
                    <tagScanConfig tagName="protoBaseDirectory" recursive="false" glob="{*.proto}"/>
                </tagScanConfigs>
            </dirScan>
        </plugin>
    </plugins>
</input>
```

### Local repository is not updated because the `install` phase is cached

Add `executionControl/runAlways` section:

```xml

<executionControl>
    <runAlways>
        <plugins>
            <plugin artifactId="maven-failsafe-plugin"/>
        </plugins>
        <executions>
            <execution artifactId="maven-dependency-plugin">
                <execIds>
                    <execId>unpack-autoupdate</execId>
                </execIds>
            </execution>
        </executions>
        <goalsLists>
            <goalsList artifactId="maven-install-plugin">
                <goals>
                    <goal>install</goal>
                </goals>
            </goalsList>
        </goalsLists>
    </runAlways>
</executionControl>
```

### Default Reconciliation Behavior

The build cache extension automatically tracks certain critical plugin properties by default, even without explicit
`executionControl` configuration. These defaults are derived from plugin parameter descriptors under
`plugin-parameters/`:

* **maven-compiler-plugin** (`compile` and `testCompile` goals): Tracks parameters marked `<cache-key>true</cache-key>` in
  `plugin-parameters/maven-compiler-plugin.xml`
* **maven-install-plugin** (`install` and `install-file` goals): Tracks parameters marked `<cache-key>true</cache-key>` in
  `plugin-parameters/maven-install-plugin.xml`

This default behavior prevents common cache invalidation issues, particularly in multi-module JPMS (Java Platform Module System)
projects where compiler version changes can cause compilation failures.

**Overriding Defaults:** When you explicitly configure `executionControl` for a plugin goal, the explicit configuration
overrides the built-in defaults for that matching plugin and goal. Other goals continue to use their defaults. For example,
to track only the `release` property for the `compile` goal of maven-compiler-plugin instead of the cache-key parameters
from `plugin-parameters/maven-compiler-plugin.xml`:

```xml
<cache xmlns="http://maven.apache.org/BUILD-CACHE-CONFIG/1.2.0">
    <configuration>
        ...
    </configuration>
    <executionControl>
        <reconcile>
            <plugins>
                <plugin artifactId="maven-compiler-plugin" goal="compile">
                    <reconciles>
                        <reconcile propertyName="release"/>
                    </reconciles>
                </plugin>
            </plugins>
        </reconcile>
    </executionControl>
</cache>
```

This configuration in your `.mvn/maven-build-cache-config.xml` file replaces the built-in defaults. You can also define
reconciliation configurations for plugins that don't have built-in defaults using the same syntax.

### Build fails because a tracked plugin parameter cannot be read

The build cache compares the value of every tracked plugin parameter with the value stored in the cache. It reads that
value from the plugin's field or getter of the same name. When a plugin version declares a tracked parameter but has
neither, the cache cannot tell whether the value changed, so the build fails instead of risking a stale cache hit:

```
Cannot read tracked parameter 'release' of Mojo org.apache.maven.plugins:maven-compiler-plugin:...:compile {execution: default-compile}: the Mojo has no field or getter named 'release', ...
```

The parameter is tracked either because your `<reconcile>` configuration lists it or because it is one of the
[default tracked parameters](#Default_Reconciliation_Behavior). Either way, you can fix the build without waiting for a
new release of the extension, in one of two ways.

**Stop tracking the parameter.** List the parameters you still want tracked for that plugin goal, and leave out the one
that cannot be read. A `<reconcile>` entry for a plugin goal replaces the defaults for that goal entirely, so list every
parameter you want to keep. The defaults are the parameters marked `<cache-key>true</cache-key>` in
`plugin-parameters/{artifactId}.xml` inside the extension JAR. For example, to keep tracking `source`, `target` and
`encoding` for the `compile` goal but stop tracking `release`:

```xml
<cache xmlns="http://maven.apache.org/BUILD-CACHE-CONFIG/1.2.0">
    <executionControl>
        <reconcile>
            <plugins>
                <plugin artifactId="maven-compiler-plugin" goal="compile">
                    <reconciles>
                        <reconcile propertyName="source"/>
                        <reconcile propertyName="target"/>
                        <reconcile propertyName="encoding"/>
                    </reconciles>
                </plugin>
            </plugins>
        </reconcile>
    </executionControl>
</cache>
```

**Track the value through an expression.** Give the parameter an `expression` attribute. The cache then evaluates the
expression instead of reading the plugin's field. The expression sees project, session and user properties, such as
`${maven.compiler.release}` or `${project.build.sourceEncoding}`, but not a value written directly in the plugin's
`<configuration>`, so set the parameter through a property if you use this workaround:

```xml
<plugin artifactId="maven-compiler-plugin" goal="compile">
    <reconciles>
        <reconcile propertyName="source"/>
        <reconcile propertyName="target"/>
        <reconcile propertyName="encoding"/>
        <reconcile propertyName="release" expression="${maven.compiler.release}"/>
    </reconciles>
</plugin>
```

### Parameter Validation and Categorization

The build cache extension includes a parameter validation system that categorizes plugin parameters and validates
reconciliation configurations against known parameter definitions.

#### Parameter Categories

Each parameter definition may contain an optional `<cache-key>` annotation:

* `<cache-key>true</cache-key>` means that changing the property's value must cause a cache miss.
* `<cache-key>false</cache-key>` or an omitted annotation means that changing the property's value does not invalidate
  the cache. The default is `false`.

The annotation is deliberately about cache identity, not how a plugin executes. Set it to `true` when the property can
change generated files, installed artifacts, project state, artifact contents, or the build success/failure outcome.
Leave it `false` when the property only changes execution policy or diagnostics without changing those observable results.

#### Validation Features

The extension validates your `<reconcile>` entries against its parameter definitions. It logs each of these warnings
once per plugin version and goal in a build:

* **Unknown parameters**: Parameters not defined in the plugin's parameter definition (WARN level)
  - May indicate a plugin version mismatch or renamed parameter
  - Suggests updating parameter definitions or removing the parameter from reconciliation

* **Non-cache-key parameters in reconciliation**: Parameters without `<cache-key>true</cache-key>` (WARN level)
  - Indicates that the parameter is not tracked by default. Your entry still tracks it, so changing its value causes a
    cache miss that may be unnecessary
  - Consider removing it or marking it as a cache key if changing it affects outputs or build success/failure

The extension does not validate entries for a plugin or goal that has no parameter definition, or entries with an
`expression`, whose `propertyName` need not be a plugin parameter. Both are supported and log no warning.

#### Adding Parameter Definitions for New Plugins

Parameter definitions are stored in `src/main/resources/plugin-parameters/{artifactId}.xml`. To add validation for a new plugin:

1. Create an XML file following the schema in `plugin-parameters.xsd`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<plugin xmlns="http://maven.apache.org/PLUGIN-PARAMETERS/1.0.0"
        xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
        xsi:schemaLocation="http://maven.apache.org/PLUGIN-PARAMETERS/1.0.0 plugin-parameters.xsd">
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-example-plugin</artifactId>

  <goals>
    <goal>
      <name>example-goal</name>
      <parameters>
        <parameter>
          <name>outputDirectory</name>
          <cache-key>true</cache-key>
          <description>Directory where output is written; changing it changes generated-file locations</description>
        </parameter>
        <parameter>
          <name>verbose</name>
          <description>Enable verbose logging; omitted cache-key defaults to false</description>
        </parameter>
      </parameters>
    </goal>
  </goals>
</plugin>
```

2. Place the file in the classpath at `plugin-parameters/{artifactId}.xml`

3. The extension will automatically load and validate against this definition

#### Version-Specific Parameter Definitions

The parameter validation system supports version-specific definitions to handle plugins that change parameters across versions. This allows accurate validation even when plugin APIs evolve.

**How Version Matching Works:**

- Definitions include a `minVersion` element specifying the minimum plugin version they apply to
- At runtime, the extension selects the definition with the highest `minVersion` that is ≤ the actual plugin version
- Multiple version-specific definitions can exist in a single file

**Example with version-specific parameters:**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<plugins xmlns="http://maven.apache.org/PLUGIN-PARAMETERS/1.0.0">
  <!-- Parameters for versions 1.0.0 through 2.x -->
  <plugin xmlns="http://maven.apache.org/PLUGIN-PARAMETERS/1.0.0">
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-example-plugin</artifactId>
    <minVersion>1.0.0</minVersion>
    <goals>
      <goal>
        <name>process</name>
        <parameters>
          <parameter>
            <name>legacyParameter</name>
            <cache-key>true</cache-key>
            <description>Deprecated in 3.0.0; changing it changes the generated result</description>
          </parameter>
        </parameters>
      </goal>
    </goals>
  </plugin>

  <!-- Parameters for versions 3.0.0+ (breaking change) -->
  <plugin xmlns="http://maven.apache.org/PLUGIN-PARAMETERS/1.0.0">
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-example-plugin</artifactId>
    <minVersion>3.0.0</minVersion>
    <goals>
      <goal>
        <name>process</name>
        <parameters>
          <parameter>
            <name>newParameter</name>
            <cache-key>true</cache-key>
            <description>Added in 3.0.0; changing it changes the generated result</description>
          </parameter>
        </parameters>
      </goal>
    </goals>
  </plugin>
</plugins>
```

**Version Selection Examples:**

- Plugin version `1.5.0` → Uses definition with `minVersion=1.0.0`
- Plugin version `3.0.0` → Uses definition with `minVersion=3.0.0`
- Plugin version `4.0.0` → Uses definition with `minVersion=3.0.0` (highest available)
- SNAPSHOT versions are handled correctly (e.g., `3.0.0-SNAPSHOT` matches `minVersion=3.0.0`)

When a newer plugin version no longer declares a parameter from the selected definition, the extension does not track
that parameter by default.

**Current Coverage**: Parameter definitions are included for `maven-compiler-plugin` and `maven-install-plugin`.

### I occasionally cached build with `-DskipTests=true`, and tests do not run now

If you add command line flags to your build, they do not participate in effective pom - Maven defers the final value
resolution to plugin runtime. To invalidate the build if the filed value is different in runtime, add a reconciliation
section
to `executionControl`:

```xml
<?xml version="1.0" encoding="UTF-8" ?>
<cache xmlns="http://maven.apache.org/BUILD-CACHE-CONFIG/1.2.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
       xsi:schemaLocation="http://maven.apache.org/BUILD-CACHE-CONFIG/1.2.0 https://maven.apache.org/xsd/build-cache-config-1.2.0.xsd">
    <configuration>
        ...
    </configuration>
    <executionControl>
        <runAlways>
            ...
        </runAlways>
        <reconcile>
            <plugins>
                <plugin artifactId="maven-surefire-plugin" goal="test">
                    <reconciles>
                        <reconcile propertyName="skip" skipValue="true"/>
                        <reconcile propertyName="skipExec" skipValue="true"/>
                        <reconcile propertyName="skipTests" skipValue="true"/>
                        <reconcile propertyName="testFailureIgnore" skipValue="true"/>
                    </reconciles>
                </plugin>
            </plugins>
        </reconcile>
    </executionControl>
</cache>
```

Please notice the `skipValue` attribute. It captures the value that makes the plugin skip execution. Think of
`skipProperty` as follows: if the build started with `-DskipTests=true`, restoring results from a build with completed
tests is safe because the local run does not require completed tests. The same logic applies to any other plugin, not
just Surefire.

### How to renormalize line endings in working copy after committing .gitattributes (git 2.16+)

Ensure you've committed (and ideally pushed everything) - no changes in the working copy. After that:

```shell
# Rewrite objects and update the index
git add --renormalize .
# Commit changes
git commit -m "Normalizing line endings."
# Remove working copy paths from the git cache
git rm --cached -r .
# Refresh with new line endings
git reset --hard
```

### I want to cache the interim build and override it later with the final version

Solution: set `-Dmaven.build.cache.remote.save.final=true` to nodes that produce final builds. Such builds will not be
overridden
and eventually will replace all interim builds

### I want to disable dependencies checksum calculation of one plugin

Set attribute `excludeDependencies` to `true` in `input/plugins/plugin` section:

```xml

<input>
    <plugins>
        <plugin artifactId="maven-surefire-plugin" excludeDependencies="true">
        </plugin>
    </plugins>
</input>
```

### I want to disable caching of compile-only builds

By default, the cache extension saves build outputs when running compile-only phases (like `mvn compile` or
`mvn test-compile`).
This allows subsequent builds to restore compiled classes without recompilation. To disable this behavior and only cache
builds that reach the package phase or later:

```shell
mvn compile -Dmaven.build.cache.cacheCompile=false
```

This is useful when:

* You want to ensure cache entries always contain packaged artifacts (JARs, WARs, etc.)
* Your workflow relies on artifacts being available in the local repository
* You prefer the traditional behavior where only complete builds are cached

### I want to cache a single goal run from the command line

Goals invoked directly, like `mvn compiler:compile`, are cached when the goal has a default lifecycle phase that
comes after `clean` — the extension treats the goal as that phase. So a second run with the same inputs restores
instead of recompiling:

```shell
mvn compiler:compile   # first run saves, second run restores
```

Goals with no default phase (for example `jetty:run` or `exec:java`) and mixed invocations such as
`mvn package dependency:tree` are left alone and just run. To turn this off:

```shell
mvn compiler:compile -Dmaven.build.cache.cacheSingleGoal=false
```

### I want `jetty:run` (or `spring-boot:run`) to reuse cached compilation

These goals compile the project first by forking a `test-compile` lifecycle before the server starts. That
forked build takes part in the cache: it restores previously cached classes instead of recompiling, and it also
saves what it builds — so the compilation is cached across runs, even from `jetty:run` alone:

```shell
mvn jetty:run     # first run: the forked test-compile builds and caches the classes
mvn jetty:run     # next run: the fork restores them from cache, then the server starts
```

For this to help, the cache entry has to actually contain the compiled output — otherwise the fork would skip
compilation and find no classes, so the extension detects that and recompiles instead. Make sure `target/classes`
(and `target/test-classes`) are cached by listing them under `<attachedOutputs>`:

```xml
<configuration>
  <attachedOutputs>
    <dirNames>
      <dirName>classes</dirName>
      <dirName>test-classes</dirName>
    </dirNames>
  </attachedOutputs>
</configuration>
```

A fork never overwrites a cache entry that a fuller build (e.g. `mvn install`) already stored, and it doesn't
require `target/test-classes` when test compilation is skipped (`-Dmaven.test.skip`, e.g. a `quick-build`
profile) or when the module has no test sources.

This works with the default builder and with parallel builds (`-T`), but not with the `concurrent` builder. The
fork's restore and save can be turned off independently:

```shell
mvn jetty:run -Dmaven.build.cache.restoreForkedExecutions=false   # always recompile, don't restore
mvn jetty:run -Dmaven.build.cache.saveForkedExecutions=false      # don't cache what the fork built
```

### I want another extension or plugin to know whether a project was restored from cache

Before running a project's mojos, the extension records its outcome as project context values. Read them with
`MavenProject#getContextValue`, from a plugin running later in the same project, a downstream project, or an
`ExecutionListener` in `projectSucceeded`/`projectFailed`:

| Key                        | Values                                                                         |
|----------------------------|--------------------------------------------------------------------------------|
| `maven.build.cache.status` | `HIT`, `PARTIAL_HIT`, `MISS`, `RESTORE_FAILED`, `SKIPPED`, `DISABLED`          |
| `maven.build.cache.source` | `LOCAL` or `REMOTE` when the status is `HIT` or `PARTIAL_HIT`, otherwise unset |

No value is set when the cache does not consider the execution, e.g. a non-cacheable command-line goal or a lifecycle
forked inside a normal build.
