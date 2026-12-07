(datasources)=
# Datasources

## Principles

Datasources are Java-objects used for I/O operations around PowSyBl.
Datasources allow users to read and write files. It is for example used under the hood by Importers to access the filesystem
during Network imports when using `Network.read()` methods.

For importers and exporters, datasources are used to access files corresponding to a single network.

## Types of datasources

Multiple types of datasources exist, depending on whether it shall be writable or not, the kind of storage used,
data location, data compression, etc.


(readonlydatasources)=
### Read-Only DataSource

`ReadOnlyDataSource` is the most basic datasource interface available. As you can tell by the name, it only provides
reading features.
It has two parameters:
- a base name, which is a prefix that can be used to consider only files with names starting with this prefix (while
reading) or as a prefix for the output file name (while writing),
- (optionally) a data extension, mainly used to disambiguate identically named data of different type.
Note: this does not apply to compression extensions.

_**Example:**
For a file named `europe.west.xiidm`, the base name could be `europe.west` for instance (or `europe` or `europe.w`
or ...), while the data extension would be `xiidm`._

The main methods `ReadOnlyDataSource` provides are:

- `exists(String fileName)` and `exists(String suffix, String ext)` to check if a file exists in the datasource
- `newInputStream(String fileName)` and `newInputStream(String suffix, String ext)` to read a file from the datasource
- `listNames(String regex)` to list the files in the datasource whose names match the regex

The methods with `String suffix, String ext` as parameters look for a file which name will be constructed as
`<basename><suffix>.<ext>`.

The classes inheriting directly `ReadOnlyDataSource` are:
- `ResourceDataSource`: datasource based on a list of java classpath resources
- `ReadOnlyMemDataSource`: datasource where data is stored in a `Map<filename, data as bytes>` in memory
- `MultipleReadOnlyDataSource`: datasource grouping multiple user-defined datasources
- `GenericReadOnlyDataSource`: datasource used to read data from any known compressed format

(writabledatasources)=
### DataSource

The `DataSource` interface extends `ReadOnlyDataSource` by adding writing features through the methods
`newOutputStream(String fileName, boolean append)` and `newOutputStream(String suffix, String ext, boolean append)`.
Those methods allow the user to write in a new file (if `append==false`) or at the end of an existing one (if
`append==true`).

This interface also provides a static convenience method, `DataSource.fromPath(Path file)`, to read data from the local
filesystem: it fails if the given path does not exist. Its counterpart in the class `Exporters`,
`createDataSource(Path file)`, is used to write data on the local filesystem: it fails if the given path exists and is
neither a regular file nor a directory. Both rely on `DataSourceUtil.createDataSource` to build the datasource.

`DataSourceUtil.createDataSource(Path directory, String baseName, String dataExtension, ArchiveFormat archiveFormat,
CompressionFormat compressionFormat, DataSourceObserver observer)` builds a datasource from explicit values: nothing is
parsed, the base name is used exactly as given. It is the recommended way to write files with a chosen name, see
[Exporting a network](#exporting-a-network).

Two classes implement the `DataSource` interface:
- `MemDataSource`: extension of `ReadOnlyMemDataSource` implementing the writing features of `DataSource`
- `AbstractFileSystemDataSource`: abstract class used to define datasources based on files present in the file system,
either directly (see below the DirectoryDataSource class and its children) or in an archive (see below the
AbstractArchiveDataSource class and its children).

(directorydatasources)=
### Directory DataSource

`DirectoryDataSource` are datasources based on files located in a specific directory directly in the file system.

Files stored and used via this type of datasource may be all compressed or not at all. Compression formats available are
defined in the class `CompressionFormat`. As of today, the following single-file compressions are available:
BZIP2, GZIP, XZ and ZSTD. Each one of those compression format has a corresponding datasource class inheriting
`DirectoryDataSource`: `Bzip2DirectoryDataSource`, `GzDirectoryDataSource`, `XZDirectoryDataSource`,
`ZstdDirectoryDataSource`.

`DirectoryDataSource` integrates the notions of base name and data extension:
- The base name is used to access files that all start with the same prefix. For example, `network` would
be a good base name if your files are `network.xiidm`, `network_mapping.csv`, etc.
- The data extension is the last extension of your main files, excluding the compression extension if they have one.
It usually corresponds to the data format extension: `csv`, `xml`, `json`, `xiidm`, etc. This extension is used
to disambiguate the files to use in the datasource: just like you can create two different datasources selecting a
different subset of files in a folder based on a different base name (e.g. `france.xiidm` and `europe.xiidm`), you can
use the data extension to select either `france.xiidm` or `france.uct`.

Even if `DirectoryDataSource` integrates the notions of base name and data extension in the methods with
`(String suffix, String ext)` as parameters, you still have the possibility to use files that do not correspond to the
base name and data extension by using the methods with `(String filename)` as parameter, excluding the compression
extension if there is one.

Note that in directory datasources, there are two behaviours for the method `listNames(String regex)`, which is used
to filter the files within the datasource. In addition to the filtering using the regex parameter, it can also
filter filenames to only keep those starting with the base name. This behaviour basename-filtering only occurs if
`allFiles` is set to `false` in the datasource. The compression extension, if there is one, is removed from the listed
names only when it ends the file name.
Setting `allFiles` to `true` is  for example very useful for the CGMES use case, in which a network is defined by
several files (TP, EQ, SV, SSH, GL, ...), often without a common prefix (base name). This makes the
`DirectoryDataSource` behave just like an `ArchiveDataSource`.
Such a directory datasource is created if the user gives an existing folder as path in either one of the `Network::read`
or one of the `Network::write` methods.

(archivedatasources)=
### Archive DataSource

`AbstractArchiveDataSource` are datasources based on files located in a specific archive, in the file system. As of today,
two classes implements `AbstractArchiveDataSource`: `ZipArchiveDataSource` and `TarArchiveDataSource`

While the files located in the archive **have to be uncompressed**, the archive file itself can be compressed, depending
on the archive format:
- A Zip archive is also already compressed so the compression format for `ZipArchiveDataSource` is always ZIP.
- A Tar archive can be compressed by: BZIP2, GZIP, XZ or ZSTD. It can also not be compressed.

Just like `DirectoryDataSource`, the archive datasources integrate the notions of base name and data extension. If not
given as a parameter in the datasource constructor, the archive file name is even defined using the base name and the
data extension, as `<directory>/<basename>.<dataExtension>.<archiveExtension>.<compressionExtension>` with the
compression extension being optional depending on the archive format. For example `network.xiidm.zip` contains
`network.xiidm`.

Unlike in directory datasources, in archive datasources the method `listNames(String regex)` filters
filenames only by the regex and not by the base name.

The data extension parsed from the name of an archive is a filter on its content only when an entry of the archive
ends with `.<dataExtension>`: `isDataExtension(String ext)` then only accepts that extension (for example `out.xiidm.zip`
containing `out.jiidm` and `out.xiidm` is read as XIIDM). Otherwise, the data extension is part of the archive name
(for example `v2` in `out.v2.zip`) and any extension is accepted.

The methods with `String suffix, String ext` as parameters (`exists`, `newInputStream` and `newOutputStream`)
designate an entry of the archive as follows:
1. the entry named `<basename><suffix>.<ext>`, if it exists;
2. otherwise, if `ext` is not empty and exactly one entry name ends with `<suffix>.<ext>`, that entry;
3. otherwise `<basename><suffix>.<ext>`, which is the name of the entry created when writing.

If several entries match the second rule, none is chosen: the archive content is never guessed. This allows to read
an archive whose name has nothing to do with the name of the file it contains, for example `renamed.zip` containing
`network.xiidm`, and to read `out.v2.zip` containing `out.v2.xiidm`.

The same rules apply when writing: if the archive has no entry named `<basename><suffix>.<ext>` but exactly one entry
ends with `<suffix>.<ext>`, `newOutputStream` replaces this entry instead of adding a second one. For example,
exporting `network.xiidm` into `renamed.zip` that already contains `old.xiidm` replaces `old.xiidm`. Use
`newOutputStream(String fileName, boolean append)` to write an entry whose exact name is chosen.

An archive name that is not located in the directory of the datasource is rejected with an `IOException` on every
access. When writing, an entry name that is absolute or contains a `..` segment is rejected with an `IOException` too.

When the archive file exists but cannot be read (for example because it is empty or corrupted), `exists` and
`newInputStream` throw an `IOException`. When the archive file does not exist, `exists` returns `false`.

## Exporting a network

A network is exported with one of the `Network.write` methods, or with a `Network.Writer`, which is symmetric to
`Network.Reader`. The exporter provides the extension of the main file it writes, for example `xiidm`, and the other
files it writes follow the base name.

### Writing to a file

```java
network.write("XIIDM", new Properties(), Path.of("/path/to/out.xiidm"));
```

The name of the requested file is interpreted as follows:
- a trailing compression or archive extension (`.gz`, `.bz2`, `.xz`, `.zst`, `.zip`, `.tar`, `.tar.gz`, ...) selects the
  compression and the archive, and is kept in the name of the produced file;
- the remaining name is then split in `<name>.<extension>`. If `<extension>` is one of the data extensions returned by
  `Exporter.getSupportedExtensions()`, it is the extension of the main file, otherwise the whole remaining name is the
  base name and the exporter appends its own extension.

The XIIDM exporter supports the extensions `xiidm`, `iidm` and `xml`. For this exporter:

| Requested file  | Produced file       | Entry of the archive |
|-----------------|---------------------|----------------------|
| `out`           | `out.xiidm`         |                      |
| `out.xiidm`     | `out.xiidm`         |                      |
| `network.xml`   | `network.xml`       |                      |
| `out.json`      | `out.json.xiidm`    |                      |
| `out.v2`        | `out.v2.xiidm`      |                      |
| `out.gz`        | `out.xiidm.gz`      |                      |
| `out.json.gz`   | `out.json.xiidm.gz` |                      |
| `out.zip`       | `out.zip`           | `out.xiidm`          |
| `out.xiidm.zip` | `out.xiidm.zip`     | `out.xiidm`          |
| `out.v2.zip`    | `out.v2.zip`        | `out.v2.xiidm`       |
| `out.tar.gz`    | `out.tar.gz`        | `out.xiidm`          |
| `out.v2.tar.gz` | `out.v2.tar.gz`     | `out.v2.xiidm`       |

If the exporter does not declare any supported extension (the default of `Exporter.getSupportedExtensions()`), the
last extension of the remaining name is considered as the data extension, and the exporter replaces it with its own
extension. The exporters of the IIDM formats (XIIDM, JIIDM and BIIDM), UCTE, Matpower, PSS/E and CGMES declare the
extensions of their main file. The comparison is case-sensitive: the UCTE and PSS/E exporters also declare the
upper-case extensions (`UCT`, `RAW` and `RAWX`) that their importers accept.

```{note}
An exporter may write another extension than the one requested. For example, the PSS/E exporter writes `raw` or `rawx`,
whatever the requested extension is: it follows the `psse.export.raw-format` parameter for a full export, and the
format of the imported case for an update export (`psse.export.update` set to `true` on a network that carries the
PSS/E model extension).
```

```{note}
Compared with the previous naming, which considered the last extension of the requested name as the data extension
whatever the exporter, the produced names change when this extension is not one the exporter declares:
`out.json` gives `out.json.xiidm` (it was `out.xiidm`), `out.v2` gives `out.v2.xiidm`, and the base name of
`out.v2.zip` is `out.v2` (it was `out`). Conversely, `network.xml` is now kept as such, `out.json` is kept by the JIIDM
exporter and `out.bin` by the BIIDM exporter. The `convert-network` command computes the names with the previous
naming, so that these last three cases apply to it too, while the others do not change (for example `out.v2` or `out.json`
with the XIIDM format still give `out.xiidm`).
```

If the requested path is an existing directory, the files are written in this directory and its name is the base name.

### Writing to a directory with a base name

When the name of the files is known, it is simpler and more explicit to give the directory and the base name: the base
name is used exactly as given and is never parsed. The directory must exist, otherwise a `PowsyblException` is thrown.

```java
// out.v2.xiidm
network.write("XIIDM", new Properties(), Path.of("/path/to"), "out.v2", null, null);

// out.xiidm.gz
network.write("XIIDM", new Properties(), Path.of("/path/to"), "out", null, CompressionFormat.GZIP);

// out.tar.gz containing out.xiidm
network.write("XIIDM", new Properties(), Path.of("/path/to"), "out", ArchiveFormat.TAR, CompressionFormat.GZIP);

// out.zip containing out.xiidm
network.write("XIIDM", new Properties(), Path.of("/path/to"), "out", ArchiveFormat.ZIP, null);
```

The produced names are:
- without archive format: `<baseName>.<extension>`, followed by the compression extension if there is a compression
  format;
- with an archive format: `<baseName>.<archive extension>`, followed by the compression extension if there is a
  compression format. It contains `<baseName>.<extension>`.

The ZIP archive format and the ZIP compression format designate the same thing, a ZIP archive, so setting only one of
them is enough. Setting the ZIP archive format with another compression format, or the ZIP compression format with the
TAR archive format, is an error.

### Network.Writer

`Network.Writer` gathers all the options of the export. It is obtained from the network with
`newWriter(Path file)`, `newWriter(Path directory, String baseName)` or `newWriter(DataSource dataSource)`, the datasource
being used as it is.

```java
network.newWriter(Path.of("/path/to"), "out")
    .setFormat("XIIDM")
    .setParameters(parameters)
    .setArchiveFormat(ArchiveFormat.TAR)
    .setCompressionFormat(CompressionFormat.GZIP)
    .setReportNode(reportNode)
    .write();
```

The format is mandatory. The archive and compression formats can only be set when the writer is created with a
directory and a base name.

### Reading back

The files written as described above can be read with `Network.read(Path)`. The reader finds the main file of an
archive from its content, see [Archive DataSource](#archive-datasource). A single compressed file is however found from
its data extension: a file `out.xiidm.gz` renamed to `renamed.gz` can no longer be read, whereas `out.xiidm` can be
renamed to `renamed.xiidm`.

## Example

Let's consider a directory containing the following files:

```
directory
├── network
├── network.south
├── network.xiidm.gz
├── network.v3.xiidm.gz
├── network_mapping.csv.gz
├── network.gz
└── toto.xiidm.gz
```

A datasource on this directory could be used this way:

```java
// Creation of a directory datasource with compression
GzDirectoryDataSource datasource = new GzDirectoryDataSource(testDir, "network", "xiidm", observer);

// Check if some files exist in the datasource by using the `exists(String fileName)` method
// Since the datasource uses Gzip compression, ".gz" is added to the provided fileName parameter
datasource.exists("test.toto"); // Returns false: the file "test.toto.gz" does not exist in the directory
datasource.exists("network.south"); // Returns false: the file "network.south.gz" does not exist
datasource.exists("network.xiidm"); // Returns true: the file "network.xiidm.gz" exists
datasource.exists("toto.xiidm"); // Returns true: the file "toto.xiidm.gz" exists

// Check if some files exist in the datasource by using the `exists(String suffix, String ext)` method
datasource.exists("_south", "reduced"); // Returns false: the file "network_south.reduced.gz" does not exist in the directory
datasource.exists(null, "xiidm"); // Returns true: the file "network.xiidm.gz" exists in the directory
datasource.exists("_mapping", "csv"); // Returns true: the file "network_mapping.csv.gz" exists in the directory

// We can create some a new file "network_test.txt.gz" and write "line1" inside
try (OutputStream os = dataSource.newOutputStream("_test", "txt", false)) {
    os.write("line1".getBytes(StandardCharsets.UTF_8));
}

// Another line can be added to the same file by setting the `append` boolean parameter to true
try (OutputStream os = dataSource.newOutputStream("_test", "txt", true)) {
    os.write("line2".getBytes(StandardCharsets.UTF_8));
}

// We can read the file
try (InputStream is = dataSource.newInputStream("_test", "txt")) {
    System.out.println(ByteStreams.toByteArray(is)); // Displays "line1" then "line2"
}

// List the files in the datasource
Set<String> files = datasource.listNames(".*");
// returns a set containing: "network", "network.south", "network.xiidm", "network.v3.xiidm", "network_test.txt", "network_mapping.csv.gz"
// The file "toto.xiidm.gz" is not listed due to the base name filtering

// Using a datasource with different parameters allows to use other files, even on the same directory
GzDirectoryDataSource totoDatasource = new GzDirectoryDataSource(testDir, "toto", "xiidm", observer);
totoDatasource.exists(null, "xiidm"); // Returns true: the file "toto.xiidm.gz" exists in the directory
Set<String> files = totoDatasource.listNames(".*");
// returns a set containing: "toto.xiidm.gz"
```
