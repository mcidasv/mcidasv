# AGENTS.md

This file provides guidance to AI coding agents working with code in this repository.

## What this is

McIDAS-V is SSEC's Java Swing/Java3D desktop application for visualizing geophysical data. It is built as a layer on top of Unidata's IDV (`ucar.unidata.idv.*`) and SSEC's VisAD (`visad.*`), both consumed as prebuilt JARs in `lib/share`. Most work here means subclassing or overriding IDV behavior, so expect to need IDV/VisAD knowledge that is not in this repo's source (only in `idv-*.jar` / `visad-*.jar`).

## Build and run

The build is Ant only (`build.xml`, ~2400 lines). There is no Maven/Gradle and no linter. Verification is: compile, run the unit tests (`ant test`, see "Unit tests" below), then run the app.

Compiles with `source`/`target` 21 (the README's "Java 8+" is out of date). The code uses JavaFX (`util/nativepathchooser`, `servermanager/LocalEntryEditor`), so the JDK must bundle it: use Azul Zulu 21 "JDK FX" (check with `java --list-modules | grep javafx`). No separate JavaFX module path is configured in `build.xml`.

Ant uses the JDK in `JAVA_HOME`. Homebrew's `ant` otherwise runs on Homebrew's newest OpenJDK, which has neither JavaFX nor `java.applet`, and the build fails with "class file for javafx.stage.DirectoryChooser not found". On macOS: `JAVA_HOME=$(/usr/libexec/java_home -v 21) ant ...`.

On Apple Silicon the build picks up `lib/native/macos-aarch64`, but the local ADDE server binaries (`lib/build/adde/macos-intel`) are x86_64 and need Rosetta.

```
ant build                 # compile everything into build/antbuild, copy lib jars + natives into dist/
ant test                  # build, then compile and run the unit tests in test/
ant jar                   # build + create dist/mcidasv-<ver>.jar and dist/local-idv-<ver>.jar
ant jar.runlarge.jpms     # build and run the app (the run target to use on modern JDKs; has the --add-opens/--add-exports flags)
ant debug.runlarge.jpms   # same, but the JVM suspends until a JDWP debugger attaches on port 8001
ant clean
ant info                  # print resolved property values
ant javadoc
ant dist                  # full release build (clean, jars, startup manager, javadoc + userguide jars)
ant nightly               # what the 4:00 AM cron job runs; does a git stash/pull --rebase first
```

`jar.runlarge` / `jar.run` / `jar.runscript` are the legacy non-JPMS variants and pass JVM flags removed from newer JDKs.

Useful `-D` overrides:

- `-Duserpath.dir=/tmp/mcidasv` — use a scratch userpath instead of the real one (`~/Documents/McIDAS-V` on macOS, `~/McIDAS-V` elsewhere). The run targets read `logback.xml` from the userpath.
- `-Daddeservers.dir=...` — location of local ADDE server binaries (defaults to `lib/build/adde/<platform>`).
- `-Duiscale=2`, `-Ddarkmode=true` — JPMS run targets only.
- `-Dpyfile=script.py` with `jar.runscript.jpms` — run a Jython script in the app.

`build-customized.xml` is a scratch file for personal Ant experiments (`ant -f build-customized.xml ...`); official build changes go in `build.xml`.

### Dependencies

All dependencies are checked-in JARs in `lib/share` (platform natives in `lib/native/<platform>`). Adding or upgrading one means touching `build.xml` in several places: the `*.version` property, the `jar.base.classpath` property, and the `mcv.libs` fileset includes. `tools/get_idv_latest.sh` and `tools/get_visad_latest.sh` (`ant getidvjars` / `ant getvisadjar`) refresh the IDV and VisAD jars.

### Unit tests

JUnit tests live in `test/`, with the same package layout as the code they test (e.g. `test/edu/wisc/ssec/mcidasv/servermanager/EntryTransformsTest.java`). JUnit is `lib/test/junit-platform-console-standalone-<junit.version>.jar`; it is kept out of `lib/share` because everything there is copied into `dist/` and shipped. The main `javac` in the `build` target excludes `test/**`, since it compiles every `.java` file under the repo root.

```
ant test                                                                 # all tests
ant test -Dtest.select="-c edu.wisc.ssec.mcidasv.servermanager.EntryTransformsTest"   # one class
ant test -Dtest.select="-m edu.wisc.ssec.mcidasv.servermanager.EntryTransformsTest#leadingHashMeansDisabled"
```

Tests run headless against `build/antbuild` (so local overrides in `ucar/` and `visad/` win, as in the app). Results are printed as a tree, with XML reports in `build/test-reports/`. Logging during tests comes from `test/logback-test.xml` (console only, warnings and errors), which replaces the app's `logback.xml`; that one writes under the userpath, which tests don't have.

Rules for agent-written changes:

- **Write new code so it can be tested.** Keep logic that doesn't need the GUI (parsing, file formats, index and subset arithmetic, unit conversion, building ADDE requests or URLs, validating user input) out of Swing listeners, choosers and display controls. Put it in plain classes or static methods, and have the GUI code call them. In practice:
  - pass in what the logic needs (values, a `File` or `Path`, a `Reader`) as parameters, rather than reading it from widgets, `McIDASV.getStaticMcv()`, the IDV object store or preferences inside the logic;
  - return results (or throw an exception) rather than updating widgets or showing dialogs from inside the logic; the GUI code decides how to show them;
  - avoid new static mutable state and singletons, which leak between tests;
  - when behavior depends on the current time, the OS or an environment variable, take it as a parameter, so a test can supply it.

  A display control or chooser then becomes a thin layer: read the widgets, call the logic, show the result.
- **New code gets tests.** The logic split out as above comes with tests in `test/`.
- **A bug fix gets a regression test** that fails before the fix and passes after it, whenever the code can run headless.
- **When something can't reasonably be tested** (Swing layout, Java3D rendering, choosers, anything that needs a running IDV), say so in the commit message or pull request, and describe the manual check that was done instead. Don't write tests that only restate the implementation or mock everything around it.
- **Before changing existing code that has no tests**, consider adding characterization tests first: tests that record what it does now, so the change can be checked against them. This matters most where a mistake returns wrong numbers instead of failing (HYDRA readers, navigation, aggregation, unit conversion).
- **Tests must work on a fresh clone, on any OS:** no network, no ADDE servers, no userpath, no absolute paths, no dependence on the machine's time zone or locale. Small fixture files can go next to the test in `test/` (anything that isn't `.java` is copied onto the test classpath; load it with `getResource`). Tests that need large sample data read its location from an environment variable and are skipped with `Assumptions.assumeTrue(...)` when it isn't set.
- **Local overrides:** where possible, each `McIDAS-V [NNNN]` change in an override gets a test, so a refresh from upstream that loses the change shows up as a failure.
- **A known bug that isn't being fixed in the same change** can be recorded as a test marked `@Disabled("Known bug: ...")` with the reason, so `ant test` still passes.
- Test classes get the McIDAS-V license header like any other source file. Name them `<ClassUnderTest>Test`, and name test methods for the behavior they check (`leadingHashMeansDisabled`, not `test1`).

## Architecture

### Source roots

The repo root is itself the Java source root; `javac` runs over all of it except `test/` (unit tests, compiled by `ant test`). Three package trees matter:

- `edu/wisc/ssec/mcidasv/` — McIDAS-V proper. Packaged into `mcidasv-<ver>.jar`.
- `ucar/` and `visad/` — **local overrides**: patched copies of individual IDV (`ucar/unidata/`), netcdf-java (`ucar/nc2/`), and VisAD (`visad/`) classes, packaged into `local-idv-<ver>.jar`, which is placed ahead of the upstream jars on the classpath so these versions win. See "Local overrides" below.
- `edu/wisc/ssec/mcidas/adde/` — ADDE protocol overrides.

### Upstream source repos (VisAD, IDV, netcdf-java)

Only the compiled jars are in this repo, but you will often need upstream source to understand or override behavior. By convention, the upstream repos are cloned as siblings of the McIDAS-V checkout. They are reference material, not part of McIDAS-V: don't edit, build, or commit in them as part of McIDAS-V work.

| Dependency  | Location         | Clone from                                  | Source root                    | Jar in `lib/share`                |
|-------------|------------------|---------------------------------------------|--------------------------------|-----------------------------------|
| VisAD       | `../visad`       | `https://github.com/visad/visad.git`        | `core/src/` (e.g. `core/src/visad/FlatField.java`) | `visad-<visad.version>.jar` |
| IDV         | `../IDV`         | `https://github.com/Unidata/IDV.git`        | `src/` (e.g. `src/ucar/unidata/idv/IntegratedDataViewer.java`) | `idv-<idv.version>.jar` |
| netcdf-java | `../netcdf-java` | `https://github.com/Unidata/netcdf-java.git` | per Gradle module, e.g. `cdm/core/src/main/java/` | `ncIdv-<ncidv.version>.jar` (bundled by IDV), `cdm-core-*.jar` |

To find a class: check for a local override in this repo first, then search the sibling repo (e.g. `find ../IDV/src -name Foo.java`). If a sibling directory is missing, tell the user and offer to clone it there (`git clone <url> ../IDV`); don't clone it somewhere else or silently fall back to decompiling the jar. The jar versions are the `*.version` properties near the top of `build.xml`. A sibling checkout may be on a different branch or commit than the jar was built from, so if exact behavior matters, check which branch the sibling is on (e.g. `../visad` is often on a feature branch) and say so.

`build.xml` itself depends on `../IDV` in one place: `idvlib.dir` (`../IDV/lib`), used by the `singlejar` target.

### Local overrides

When a fix has to be made inside an IDV, VisAD, or netcdf-java class, copy that class into this repo at the same package path and modify it here. Follow this process:

1. **Check for an existing override first** (e.g. `ls ucar/unidata/idv/ui/Foo.java`). If one exists, work on it; don't re-copy over it.
2. **Bring in the latest copy, unaltered.** Update the sibling repo (`git -C ../IDV pull`) and copy the `.java` file byte-for-byte: keep the upstream license header (do not add the McIDAS-V header), formatting, and line endings exactly as they are.
3. **Commit it by itself as a "Clean override"**, with no other changes in the commit. The commit message body must record exactly which upstream version was copied, since the file itself can't carry that information. Get it from the sibling repo, and confirm the file has no local modifications there:

   ```
   git -C ../IDV status --porcelain -- src/ucar/unidata/view/geoloc/LatLonAxisScaleInfo.java   # must print nothing
   git -C ../IDV log -1 --format='%H %cs' -- src/ucar/unidata/view/geoloc/LatLonAxisScaleInfo.java
   git -C ../IDV branch --show-current
   ```

   ```
   Clean override: LatLonAxisScaleInfo.java from IDV [3238]

   Upstream: https://github.com/Unidata/IDV
   Path: src/ucar/unidata/view/geoloc/LatLonAxisScaleInfo.java
   Commit: <full SHA of the last upstream commit that touched the file> (<date>)
   Branch: master
   ```

   Use the SHA of the last commit that modified the file, not the sibling's `HEAD`; it stays meaningful as upstream moves on, and `git -C ../IDV log <sha>..origin/master -- <path>` then shows exactly what upstream has changed since the override was taken.
4. **Then make the McIDAS-V changes in separate, later commits.** Mark each change in the override with a `McIDAS-V` comment explaining it, including the inquiry number where there is one, e.g. `// McIDAS-V [3238]: use the display's font scale instead of a fixed size`. For multi-line changes, bracket the block with `// McIDAS-V [3238] start: ...` and `// McIDAS-V [3238] end`. Mark removed upstream code too, either by commenting it out with a marker or by leaving a marker comment where it was. Don't reformat or reorganize upstream code you aren't changing, so the diff against upstream stays small.

This keeps `git diff <clean-override-commit> -- <file>` an exact record of what McIDAS-V changed, and `grep -rn 'McIDAS-V' <file>` a quick index of it, which is what you need when upstream changes and the override has to be refreshed. When an IDV/VisAD/netcdf-java jar is upgraded, existing overrides can silently mask upstream fixes; for each override, use the recorded commit to check whether upstream has changed the file since, and if so redo the clean override (recording the new commit) and reapply the marked McIDAS-V changes.

### How McIDAS-V plugs into IDV

`edu.wisc.ssec.mcidasv.McIDASV` (the main class) extends `ucar.unidata.idv.IntegratedDataViewer` and overrides the `doMake*Manager()` factory methods to substitute McIDAS-V subclasses of IDV's managers: `ArgumentManager`, `StateManager`, `ResourceManager`, `PersistenceManager` (bundles), `McIdasPreferenceManager`, `JythonManager`, `McvPluginManager`, `ViewManagerManager`, `ui.UIManager`, `chooser.McIdasChooserManager`, etc. Cross-cutting behavior changes generally belong in one of these manager subclasses.

### Resource-driven registration

Much of the application is wired by XML in `edu/wisc/ssec/mcidasv/resources/`, not by code. `mcidasv.properties` sets `idv.resourcefiles` to `mcidasv.rbi`, the resource bundle index that points at every other resource file (layered: user path, site path, app path, then IDV's own defaults). Adding a new feature class typically requires a matching entry:

- data sources → `datasource.xml` (factory class + file patterns)
- choosers → `choosers.xml`
- display controls → `controls.xml`
- menus/actions/toolbar → `defaultmenu.xml`, `actions.xml`, `toolbar.xml`
- window layouts → `skins/`
- derived quantities/formulas, parameter defaults, color tables, projections, stations → the similarly named XML files

Non-code resources belong under `resources/` (`images/` is deprecated).

### Main packages under `edu.wisc.ssec.mcidasv`

- `chooser` (and `chooser.adde`) — data chooser UIs; `data` — data sources and adapters; `control` — display controls; `display` — VisAD displayables. These follow IDV's chooser → DataSource → DataChoice → DisplayControl pipeline.
- `data/hydra`, `display/hydra`, `control` (MultiSpectral, etc.) — HYDRA multi/hyperspectral satellite support (largest subsystem in `data`).
- `servermanager` — local and remote ADDE dataset management, including launching the bundled local ADDE server (`mcservl`) binaries.
- `startupmanager` — a separate small app (own JAR, `ant startupmanager`) that edits JVM/startup options consumed by the `release/runMcV*` launch scripts. It is deliberately packaged with minimal dependencies; avoid pulling main-app classes into it.
- `jython` — the interactive Jython console (also built as its own JAR).
- `ui` — `UIManager`, tabbed/window management, the Jython text components.
- `adt` — Advanced Dvorak Technique tropical cyclone analysis.

### Jython scripting layer

`resources/python/` holds the Jython (2.7) library that implements the user-facing scripting API (`background.py`, `interactive.py`, `mcvadde.py`, sensor-specific `*Functions.py`, `utilities/`). These files are loaded via the `idv.resource.jython` section of `mcidasv.rbi`, so a new library file needs an entry there. This is Jython 2.7 code running inside the JVM — Python 2 syntax, Java classes imported directly, no CPython-only packages. `ant jythondocs` generates HTML API docs from the docstrings via `tools/apidocs`.

### Other directories

- `docs/userguide/processed/` — user guide HTML, bundled into the app as a JavaHelp jar. It is synced from the web server by automated commits ("Dreamweaver updates synced from web server"); don't hand-edit as part of code changes unless asked.
- `release/` — install4j project (`mcidasv.install4j`), launcher scripts (`runMcV`, `runMcV.bat`, ...), custom JRE jmods, installer custom code. Installer/app-bundle/signing targets in `build.xml` need install4j and signing credentials passed via `-D` properties.
- `tools/` — release and maintenance scripts (`update_versions.sh`, `set_copyright.sh`, `make_new_release.sh`, ...).

## Conventions

- Commit messages: a short imperative summary followed by the McIDAS-V Inquiry number in brackets, e.g. `Fixes for Go to Address [3261]`.
- Every Java source file starts with the McIDAS-V LGPL license header (see any file under `edu/wisc/ssec/mcidasv`); the copyright year range is maintained by `tools/set_copyright.sh`.
- Version lives in `resources/version.properties`; `build.properties` is generated from it at build time and is gitignored.
- Logging is SLF4J/logback (`logback.xml` at the repo root); other logging APIs are bridged to SLF4J.

### Code style for new code

These apply to new code and to the lines a change touches. Don't reformat existing code you aren't otherwise changing, and in local overrides they apply only to McIDAS-V's own changes (see "Local overrides").

- **Prefer plain, step-by-step code to compact tricks**, unless the plain version is significantly slower. When the faster code is harder to follow, add a short comment saying why it's written that way.
- **Explain arithmetic, especially in nested loops.** When code computes array indices, offsets or coordinates, the reader should be able to check it from the comments without reverse-engineering the data layout. Say:
  - how a flattened array is laid out, e.g. `// coordinates holds x, y, z for each vertex, two vertices per segment, so segment i starts at 6 * i and its second vertex at 6 * i + 3`;
  - what each loop variable runs over (segments, vertices, scan lines, channels), and what the bounds are;
  - the units and coordinate system of the values (degrees or radians, display or data coordinates, lat/lon or line/element);
  - the formula or geometry being applied and why, with a reference when it comes from a paper, a document or another code base.
- **Prefer named values to bare numbers:** `int floatsPerVertex = 3;` or a named constant rather than a `3` that appears in several index expressions.
- **Comment the reason, not the mechanics:** "skip segments that cross the projection seam, or they draw a line across the whole map" is useful; "loop over segments" is not.
