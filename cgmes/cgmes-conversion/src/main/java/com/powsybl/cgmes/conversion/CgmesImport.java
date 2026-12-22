/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */

package com.powsybl.cgmes.conversion;

import com.google.auto.service.AutoService;
import com.google.common.io.ByteStreams;
import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior;
import com.powsybl.cgmes.conversion.naming.NamingStrategyFactory;
import com.powsybl.cgmes.model.CgmesModel;
import com.powsybl.cgmes.model.CgmesModelFactory;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesOnDataSource;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesDifferenceXmlReader;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.compress.SafeZipInputStream;
import com.powsybl.commons.concurrent.CleanableExecutors;
import com.powsybl.commons.config.PlatformConfig;
import com.powsybl.commons.datasource.CompressionFormat;
import com.powsybl.commons.datasource.DataSource;
import com.powsybl.commons.datasource.DataSourceUtil;
import com.powsybl.commons.datasource.GenericReadOnlyDataSource;
import com.powsybl.commons.datasource.ReadOnlyDataSource;
import com.powsybl.commons.parameters.ConfiguredParameter;
import com.powsybl.commons.parameters.Parameter;
import com.powsybl.commons.parameters.ParameterDefaultValueConfig;
import com.powsybl.commons.parameters.ParameterScope;
import com.powsybl.commons.parameters.ParameterType;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.util.ServiceLoaderCache;
import com.powsybl.iidm.network.Importer;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.triplestore.api.TripleStoreFactory;
import com.powsybl.triplestore.api.TripleStoreOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.zip.ZipInputStream;

import static com.powsybl.commons.xml.XmlUtil.getXMLInputFactory;
import static java.util.function.Predicate.not;

/**
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 */
@AutoService(Importer.class)
public class CgmesImport implements Importer {

    public enum FictitiousSwitchesCreationMode {
        ALWAYS,
        ALWAYS_EXCEPT_SWITCHES,
        NEVER
    }

    public enum SubnetworkDefinedBy {
        FILENAME,
        MODELING_AUTHORITY
    }

    public CgmesImport(PlatformConfig platformConfig, List<CgmesImportPreProcessor> preProcessors, List<CgmesImportPostProcessor> postProcessors) {
        this.platformConfig = platformConfig;
        this.defaultValueConfig = new ParameterDefaultValueConfig(platformConfig);
        this.preProcessors = Objects.requireNonNull(preProcessors).stream()
                .collect(Collectors.toMap(CgmesImportPreProcessor::getName, e -> e));
        this.postProcessors = Objects.requireNonNull(postProcessors).stream()
                .collect(Collectors.toMap(CgmesImportPostProcessor::getName, e -> e));
        String boundaryPath = platformConfig.getConfigDir()
                .map(dir -> dir.resolve(FORMAT).resolve("boundary"))
                .map(Path::toString)
                .orElse(null);
        // Boundary location parameter cannot be static
        // because we want its default value
        // to depend on the received platformConfig
        boundaryLocationParameter = new Parameter(
                BOUNDARY_LOCATION,
                ParameterType.STRING,
                "The location of boundary files",
                boundaryPath,
                null,
                ParameterScope.TECHNICAL);
        preProcessorsParameter = new Parameter(
                PRE_PROCESSORS,
                ParameterType.STRING_LIST,
                "Pre processors",
                Collections.emptyList(),
                preProcessors.stream().map(CgmesImportPreProcessor::getName).collect(Collectors.toList()));
        postProcessorsParameter = new Parameter(
                POST_PROCESSORS,
                ParameterType.STRING_LIST,
                "Post processors",
                Collections.emptyList(),
                postProcessors.stream().map(CgmesImportPostProcessor::getName).collect(Collectors.toList()));
    }

    public CgmesImport(PlatformConfig platformConfig) {
        this(platformConfig,
                new ServiceLoaderCache<>(CgmesImportPreProcessor.class).getServices(),
                new ServiceLoaderCache<>(CgmesImportPostProcessor.class).getServices());
    }

    public CgmesImport(List<CgmesImportPreProcessor> preProcessors, List<CgmesImportPostProcessor> postProcessors) {
        this(PlatformConfig.defaultConfig(), preProcessors, postProcessors);
    }

    public CgmesImport() {
        this(PlatformConfig.defaultConfig());
    }

    @Override
    public List<Parameter> getParameters() {
        List<Parameter> allParams = new ArrayList<>(STATIC_PARAMETERS);
        allParams.add(boundaryLocationParameter);
        allParams.add(postProcessorsParameter);
        return ConfiguredParameter.load(allParams, getFormat(), defaultValueConfig);
    }

    @Override
    public boolean exists(ReadOnlyDataSource ds) {
        CgmesOnDataSource cds = new CgmesOnDataSource(ds);
        try {
            return cds.exists();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public String getComment() {
        return "ENTSO-E CGMES version 2.4.15";
    }

    @Override
    public String getFormat() {
        return FORMAT;
    }

    @Override
    public List<String> getSupportedExtensions() {
        return List.of("xml");
    }

    @Override
    public Network importData(ReadOnlyDataSource ds, NetworkFactory networkFactory, Properties p, ReportNode reportNode) {
        Objects.requireNonNull(ds);
        Objects.requireNonNull(networkFactory);
        Objects.requireNonNull(reportNode);
        if (Parameter.readBoolean(getFormat(), p, IMPORT_CGM_WITH_SUBNETWORKS_PARAMETER, defaultValueConfig)) {
            SubnetworkDefinedBy separatingBy = SubnetworkDefinedBy.valueOf(Parameter.readString(getFormat(),
                            p, IMPORT_CGM_WITH_SUBNETWORKS_DEFINED_BY_PARAMETER, defaultValueConfig));
            Set<ReadOnlyDataSource> dss = new MultipleGridModelChecker(ds).separate(separatingBy);
            if (dss.size() > 1) {
                return Network.merge(importSubnetworks(dss, networkFactory, p, reportNode, subnetworksImportThreadCount(p)));
            }
        }
        ReportNode tripleStoreReportNode = CgmesReports.readingCgmesTriplestoreReport(reportNode);
        ReportNode conversionReportNode = CgmesReports.importingCgmesFileReport(reportNode, ds.getBaseName());
        return importNetwork(ds, networkFactory, p, tripleStoreReportNode, conversionReportNode);
    }

    private int subnetworksImportThreadCount(Properties p) {
        int requestedThreadCount = Parameter.readInteger(getFormat(), p, IMPORT_CGM_WITH_SUBNETWORKS_THREAD_COUNT_PARAMETER, defaultValueConfig);
        // Keep one processor free for the rest of the application
        // Math.clamp throws if min > max: on a single processor machine, max must not drop to 0
        int threadCount = Math.clamp(requestedThreadCount, 1, Math.max(1, Runtime.getRuntime().availableProcessors() - 1));
        if (threadCount < requestedThreadCount) {
            LOGGER.warn("{} threads requested to import CGMES subnetworks, limited to {} based on available processors",
                    requestedThreadCount, threadCount);
        }
        return threadCount;
    }

    /**
     * Imports every subnetwork data source into its own {@link Network}, concurrently if {@code threadCount > 1}.
     * <p>{@link ReportNode} is not safe for concurrent mutation of the same parent, so every child report node
     * used by the subnetwork imports is created here, sequentially, before any parallel work is dispatched.
     * Package-private to support unit testing.
     */
    Network[] importSubnetworks(Set<ReadOnlyDataSource> dss, NetworkFactory networkFactory, Properties p, ReportNode reportNode, int threadCount) {
        if (threadCount < 1) {
            throw new PowsyblException("Invalid thread count to import CGMES subnetworks: " + threadCount);
        }
        // dss is sorted deterministically by MultipleGridModelChecker, so import order (and therefore the
        // produced report) does not depend on the thread count used.
        List<ReadOnlyDataSource> dsList = new ArrayList<>(dss);
        List<ReportNode> tripleStoreReportNodes = new ArrayList<>(dsList.size());
        List<ReportNode> conversionReportNodes = new ArrayList<>(dsList.size());
        for (ReadOnlyDataSource ds : dsList) {
            tripleStoreReportNodes.add(CgmesReports.readingCgmesTriplestoreReport(reportNode));
            conversionReportNodes.add(CgmesReports.importingCgmesFileReport(reportNode, ds.getBaseName()));
        }

        if (threadCount == 1) {
            Network[] networks = new Network[dsList.size()];
            for (int i = 0; i < dsList.size(); i++) {
                networks[i] = importNetwork(dsList.get(i), networkFactory, p, tripleStoreReportNodes.get(i), conversionReportNodes.get(i));
            }
            return networks;
        }

        try (StoppableExecutorService executor = new StoppableExecutorService(
                CleanableExecutors.newFixedThreadPool("cgmes-cgm-import", Math.min(threadCount, dsList.size())))) {
            List<Future<Network>> futures = new ArrayList<>(dsList.size());
            for (int i = 0; i < dsList.size(); i++) {
                int idx = i;
                futures.add(executor.get().submit(() -> importNetwork(dsList.get(idx), networkFactory, p, tripleStoreReportNodes.get(idx), conversionReportNodes.get(idx))));
            }
            Network[] networks = new Network[dsList.size()];
            // It is fine to retrieve the result sequentially.
            // Futures already run in parallel on the executor, so blocking on them in submission order costs nothing.
            // An ExecutorCompletionService would only save time here if collecting a finished result were expensive,
            // which it isn't (we are only putting network objects in the list, this is a cheap operation).
            for (int i = 0; i < futures.size(); i++) {
                networks[i] = futures.get(i).get();
            }
            return networks;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PowsyblException("Interrupted while importing CGMES subnetworks", e);
        } catch (ExecutionException e) {
            throw new PowsyblException("Failed to import CGMES subnetwork", e.getCause() != null ? e.getCause() : e);
        }
    }

    /**
     * Reads the CGMES model of a single network (or subnetwork) and converts it to IIDM.
     * <p>Report nodes are received rather than created from a parent, so that this method can safely run concurrently
     * for several subnetworks (see {@link #importSubnetworks}).
     */
    private Network importNetwork(ReadOnlyDataSource ds, NetworkFactory networkFactory, Properties p, ReportNode tripleStoreReportNode, ReportNode conversionReportNode) {
        // Triple store loading and conversion do not check for interruption: at least do not start when interrupted
        if (Thread.currentThread().isInterrupted()) {
            throw new PowsyblException("Interrupted while importing CGMES subnetwork " + ds.getBaseName());
        }
        CgmesModel cgmes = createCgmesModel(ds, p, tripleStoreReportNode);
        return new Conversion(cgmes, config(p), activatedPreProcessors(p), activatedPostProcessors(p), networkFactory).convert(conversionReportNode);
    }

    private record StoppableExecutorService(ExecutorService delegate) implements AutoCloseable {
        ExecutorService get() {
            return delegate;
        }

        @Override
        public void close() {
            // On success all futures are already done, so shutdown() and shutdownNow() are equivalent.
            // On failure or interruption the whole import fails anyway: shutdownNow() drops the queued subnetwork
            // imports which gives the fastest failure (instead of running them for nothing as shutdown() would).
            delegate.shutdownNow();
            // Subnetwork imports do not react to interruption: wait for running ones so that none of them keeps
            // mutating its ReportNode after the caller has received the result or the exception.
            // 5 minutes should be more than enough on "normally" sized CGMES inputs.
            try {
                if (!delegate.awaitTermination(5, TimeUnit.MINUTES)) {
                    LOGGER.warn("CGMES subnetwork import threads still running after 5 minutes");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Update the network with the CGMES files of the data source.
     * A data source with a difference model file must contain only difference model XML files: one EQ, one SSH, or one EQ and one SSH.
     * The update imports them with {@link CgmesDifferenceImport} and {@link #DIFFERENCE_CONFLICT_BEHAVIOR}.
     */
    @Override
    public void update(Network network, ReadOnlyDataSource ds, Properties p, ReportNode reportNode) {
        List<String> differenceModelFiles = differenceModelFiles(ds);
        if (!differenceModelFiles.isEmpty()) {
            updateWithDifferenceModels(network, ds, differenceModelFiles, p, reportNode);
        } else {
            updateWithCgmesFiles(network, ds, p, reportNode);
        }
    }

    private void updateWithCgmesFiles(Network network, ReadOnlyDataSource ds, Properties p, ReportNode reportNode) {
        // Identifiers must be read as during the import, otherwise the CGMES data does not match the network elements
        TripleStoreOptions tripleStoreOptions = tripleStoreOptions(p);
        tripleStoreOptions.setQueryCatalog(Conversion.QUERY_CATALOG_NAME_UPDATE);
        ReadOnlyDataSource alternativeDataSourceForBoundary = null;
        CgmesModel cgmes = CgmesModelFactory.create(
                ds,
                alternativeDataSourceForBoundary,
                tripleStore(p),
                reportNode,
                tripleStoreOptions);
        Conversion conversion = new Conversion(cgmes, config(p));
        conversion.update(network, reportNode);
        cgmes.close();
    }

    /**
     * The difference model files of the data source. Throws if the data source also contains another CGMES file.
     */
    private static List<String> differenceModelFiles(ReadOnlyDataSource ds) {
        Set<String> names = new CgmesOnDataSource(ds).names();
        List<String> differenceModels = names.stream()
                .filter(name -> isDifferenceModelFile(ds, name))
                .sorted()
                .toList();
        if (!differenceModels.isEmpty() && names.size() > differenceModels.size()) {
            throw new PowsyblException("An update with a difference model needs a data source with only difference model files. "
                    + "The data source contains the CGMES files " + names.stream().sorted().toList()
                    + ", with the difference models " + differenceModels);
        }
        return differenceModels;
    }

    private static boolean isDifferenceModelFile(ReadOnlyDataSource ds, String name) {
        boolean differenceModel;
        try (InputStream in = ds.newInputStream(name)) {
            if (isZip(name)) {
                try (SafeZipInputStream zis = new SafeZipInputStream(new ZipInputStream(in), 1, 1024000L)) {
                    zis.getNextEntry();
                    differenceModel = CgmesDifferenceXmlReader.isDifferenceModel(zis);
                }
            } else {
                differenceModel = CgmesDifferenceXmlReader.isDifferenceModel(in);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return differenceModel;
    }

    private static boolean isZip(String name) {
        return name.substring(name.lastIndexOf('.') + 1).equals(CompressionFormat.ZIP.getExtension());
    }

    /**
     * Plan all the differences, then apply them.
     */
    private void updateWithDifferenceModels(Network network, ReadOnlyDataSource ds, List<String> names, Properties p, ReportNode reportNode) {
        List<CgmesDifferenceModel> differences = names.stream().map(name -> readDifferenceModel(ds, name)).toList();
        UnsupportedChangeBehavior behavior = UnsupportedChangeBehavior.valueOf(
                Parameter.readString(getFormat(), p, DIFFERENCE_CONFLICT_BEHAVIOR_PARAMETER, defaultValueConfig));
        CgmesDifferenceImport.apply(network, CgmesDifferenceImport.plan(network, differences, behavior),
                Objects.requireNonNullElseGet(p, Properties::new), reportNode);
    }

    private static CgmesDifferenceModel readDifferenceModel(ReadOnlyDataSource ds, String name) {
        if (isZip(name)) {
            throw new PowsyblException("The difference model file " + name + " is a zip file in the data source. "
                    + "The update reads a difference model only from an XML file");
        }
        CgmesDifferenceModel difference;
        try (InputStream is = ds.newInputStream(name)) {
            difference = CgmesDifferenceXmlReader.read(is);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return difference;
    }

    static class FilteredReadOnlyDataSource implements ReadOnlyDataSource {
        private final ReadOnlyDataSource ds;
        // The modeling authority or IGM name that this subnetwork was separated by, used to sort subnetworks deterministically.
        private final String key;
        private final Predicate<String> filter;

        FilteredReadOnlyDataSource(ReadOnlyDataSource ds, String key, Predicate<String> filter) {
            this.ds = ds;
            this.key = key;
            this.filter = filter;
        }

        String getKey() {
            return key;
        }

        @Override
        public String getBaseName() {
            return ds.getBaseName();
        }

        @Override
        public boolean exists(String suffix, String ext) throws IOException {
            return ds.exists(suffix, ext) && filter.test(DataSourceUtil.getFileName(getBaseName(), suffix, ext));
        }

        @Override
        public boolean isDataExtension(String ext) {
            return ds.isDataExtension(ext);
        }

        @Override
        public boolean exists(String fileName) throws IOException {
            return ds.exists(fileName) && filter.test(fileName);
        }

        @Override
        public InputStream newInputStream(String suffix, String ext) throws IOException {
            if (filter.test(DataSourceUtil.getFileName(getBaseName(), suffix, ext))) {
                return ds.newInputStream(suffix, ext);
            }
            throw new IOException(DataSourceUtil.getFileName(getBaseName(), suffix, ext) + " not found");
        }

        @Override
        public InputStream newInputStream(String fileName) throws IOException {
            if (filter.test(fileName)) {
                return ds.newInputStream(fileName);
            }
            throw new IOException(fileName + " not found");
        }

        @Override
        public Set<String> listNames(String regex) throws IOException {
            return ds.listNames(regex).stream().filter(filter).collect(Collectors.toSet());
        }
    }

    static class MultipleGridModelChecker {
        // Subnetworks are sorted by their key (modeling authority or IGM name) so that import order,
        // and the resulting report, are deterministic and do not depend on hash-based Set iteration order.
        private static final Comparator<ReadOnlyDataSource> SUBNETWORK_ORDER =
                Comparator.comparing(ds -> ((FilteredReadOnlyDataSource) ds).getKey());
        // We rely on the CIMXML pattern:
        // <effectiveDateTime>_<businessProcess>_<sourcingActor>_<modelPart>_<fileVersion>
        // we define igmName := sourcingActor
        private static final int SOURCING_ACTOR_INDEX = 2;

        private final ReadOnlyDataSource dataSource;
        private XMLInputFactory xmlInputFactory;

        MultipleGridModelChecker(ReadOnlyDataSource dataSource) {
            this.dataSource = dataSource;
        }

        Set<ReadOnlyDataSource> separate(SubnetworkDefinedBy separatingBy) {
            // If it is a CGM, create a filtered dataset for each IGM.
            // In the dataset for each IGM we must include:
            // - Its own files.
            // - The boundaries (we will read the boundaries multiple times, one for each IGM).
            // - Any other shared instance files (files that do not contain the name of any IGMs identified).
            // An example of shared file is the unique SV from a CGM solved case
            // Shared files will be also loaded multiple times, one for each IGM
            return switch (separatingBy) {
                case MODELING_AUTHORITY -> separateByModelingAuthority();
                case FILENAME -> separateByIgmName();
            };
        }

        private static boolean isEquipmentCore(String profile) {
            return profile.contains("/EquipmentCore/") || profile.contains("/CIM/CoreEquipment");
        }

        private Set<ReadOnlyDataSource> separateByModelingAuthority() {
            xmlInputFactory = getXMLInputFactory();
            Map<String, List<String>> igmNames = new CgmesOnDataSource(dataSource).names().stream()
                    // We consider IGMs only the modeling authorities that have an EQ file
                    // The CGM SV should have the MA of the merging agent
                    .map(name ->
                            readModelingAuthority(name, MultipleGridModelChecker::isEquipmentCore)
                            .map(ma -> Map.entry(ma, name)))
                    .flatMap(Optional::stream)
                    .collect(Collectors.toMap(Map.Entry::getKey, e -> new ArrayList<>(List.of(e.getValue()))));
            if (!igmNames.isEmpty()) {
                LOGGER.info("IGM EQ files identified by Modeling Authority:");
                igmNames.forEach((k, v) -> LOGGER.info("  {} {}", k, v.get(0)));
            }
            // If we only have found one IGM there is no need to partition
            if (igmNames.size() == 1) {
                return Set.of(dataSource);
            }
            Set<String> shared = new HashSet<>();
            Set<String> processed = igmNames.values().stream().flatMap(List::stream).collect(Collectors.toSet());
            new CgmesOnDataSource(dataSource).names().stream()
                    // We read the modeling authorities present in the rest of instance files
                    // and mark the instance name as linked to an IGM or as shared
                    .filter(not(processed::contains))
                    .filter(not(MultipleGridModelChecker::isBoundary))
                    .forEach(name -> {
                        Optional<String> ma = readModelingAuthority(name);
                        if (ma.isPresent() && igmNames.containsKey(ma.get())) {
                            igmNames.get(ma.get()).add(name);
                        } else {
                            shared.add(name);
                        }
                    });
            // Build one data source for each IGM found
            if (!igmNames.isEmpty()) {
                LOGGER.info("IGM files identified by Modeling Authority:");
                igmNames.forEach((k, v) -> LOGGER.info("  {} {}", k, String.join(",", v)));
                if (!shared.isEmpty()) {
                    LOGGER.info("Shared files:");
                    shared.forEach(name -> LOGGER.info("  {}", name));
                }
                LOGGER.info("Boundaries:");
                try {
                    dataSource.listNames(".*").stream().filter(MultipleGridModelChecker::isBoundary).forEach(name -> LOGGER.info("  {}", name));
                } catch (IOException e) {
                    throw new PowsyblException(e);
                }
            }
            return igmNames.keySet().stream()
                    .<ReadOnlyDataSource>map(ma -> new FilteredReadOnlyDataSource(dataSource, ma,
                            name -> isBoundary(name) || igmNames.get(ma).contains(name) || shared.contains(name)))
                    .collect(Collectors.toCollection(() -> new TreeSet<>(SUBNETWORK_ORDER)));
        }

        private Optional<String> readModelingAuthority(String name) {
            return readModelingAuthority(name, profile -> true);
        }

        private Optional<String> readModelingAuthority(String name, Predicate<String> profileChecker) {
            String modelingAuthority = null;
            try (InputStream in = dataSource.newInputStream(name)) {
                String fileExtension = name.substring(name.lastIndexOf('.') + 1);
                if (fileExtension.equals(CompressionFormat.ZIP.getExtension())) {
                    try (SafeZipInputStream zis = new SafeZipInputStream(new ZipInputStream(in), 1, 1024000L)) {
                        zis.getNextEntry();
                        modelingAuthority = readModelingAuthority(zis, profileChecker);
                    }
                } else {
                    modelingAuthority = readModelingAuthority(in, profileChecker);
                }
            } catch (IOException | XMLStreamException e) {
                throw new PowsyblException(e);
            }
            return Optional.ofNullable(modelingAuthority);
        }

        private boolean isStartModelingAuthority(XMLStreamReader reader, int token) {
            return token == XMLStreamConstants.START_ELEMENT && reader.getLocalName().equals(CgmesNames.MODELING_AUTHORITY_SET);
        }

        private boolean isStartProfile(XMLStreamReader reader, int token) {
            return token == XMLStreamConstants.START_ELEMENT && reader.getLocalName().equals(CgmesNames.PROFILE);
        }

        private boolean isEndModel(XMLStreamReader reader, int token) {
            return token == XMLStreamConstants.END_ELEMENT && reader.getLocalName().equals(CgmesNames.FULL_MODEL);
        }

        private String readModelingAuthority(InputStream is, Predicate<String> profileChecker) throws XMLStreamException {
            String modelingAuthority = null;
            boolean profileChecked = false;
            XMLStreamReader reader = null;
            try {
                reader = xmlInputFactory.createXMLStreamReader(is);
                boolean stopReading = false;
                while (reader.hasNext() && !stopReading) {
                    int token = reader.next();
                    if (isStartModelingAuthority(reader, token)) {
                        modelingAuthority = reader.getElementText();
                        if (profileChecked) {
                            stopReading = true;
                        }
                    } else if (isStartProfile(reader, token)) {
                        String profile = reader.getElementText();
                        // We may encounter multiple profiles,
                        // Equipment core and short-circuits for example.
                        // If at least one of the profiles checks ok it is enough to accept the modeling authority
                        if (!profileChecked) {
                            profileChecked = profileChecker.test(profile);
                        }
                    } else if (isEndModel(reader, token)) {
                        // Try to finish parsing the input file as soon as we can
                        // If we do not have found a modeling authority set inside the FullModel object, exit with unknown
                        stopReading = true;
                    }
                }
            } finally {
                if (reader != null) {
                    reader.close();
                }
            }
            // We may have read a modeling authority,
            // but if we haven't been able to check that one of the profiles checks ok we discard it
            if (!profileChecked) {
                modelingAuthority = null;
            }
            return modelingAuthority;
        }

        private Set<ReadOnlyDataSource> separateByIgmName() {
            // Here we obtain the IGM name from the EQ filenames,
            // and rely on it to find related SSH, TP files,
            Set<String> igmNames = new CgmesOnDataSource(dataSource).names().stream()
                    .filter(CgmesSubset.EQUIPMENT::isValidName)
                    .map(name -> name.split("_")[SOURCING_ACTOR_INDEX])
                    .collect(Collectors.toSet());
            return igmNames.stream()
                    .<ReadOnlyDataSource>map(igmName -> new FilteredReadOnlyDataSource(dataSource, igmName, name -> matchesIgmName(name, igmName)
                            || isBoundary(name)
                            || isShared(name, igmNames)))
                    .collect(Collectors.toCollection(() -> new TreeSet<>(SUBNETWORK_ORDER)));
        }

        private static boolean isBoundary(String name) {
            return CgmesSubset.EQUIPMENT_BOUNDARY.isValidName(name) || CgmesSubset.TOPOLOGY_BOUNDARY.isValidName(name);
        }

        private static boolean matchesIgmName(String name, String igmName) {
            // Match the sourcingActor segment exactly, not just as a substring,
            // so that an IGM name that is a substring of another one (for example "Galia" in "HVDC-Nordheim-Galia")
            // does not wrongly pull files of the other IGM into this one.
            String[] parts = name.split("_");
            return parts.length > SOURCING_ACTOR_INDEX && parts[SOURCING_ACTOR_INDEX].equals(igmName);
        }

        private static boolean isShared(String name, Set<String> allIgmNames) {
            // The name does not match the name of one the IGMs
            return allIgmNames.stream()
                    .noneMatch(igmName -> matchesIgmName(name, igmName));
        }
    }

    public CgmesModel readCgmes(ReadOnlyDataSource ds, Properties p, ReportNode reportNode) {
        ReportNode tripleStoreReportNode = CgmesReports.readingCgmesTriplestoreReport(reportNode);
        return createCgmesModel(ds, p, tripleStoreReportNode);
    }

    private CgmesModel createCgmesModel(ReadOnlyDataSource ds, Properties p, ReportNode tripleStoreReportNode) {
        return CgmesModelFactory.create(ds, boundary(p), tripleStore(p), tripleStoreReportNode, tripleStoreOptions(p));
    }

    private TripleStoreOptions tripleStoreOptions(Properties p) {
        TripleStoreOptions options = new TripleStoreOptions();
        String sourceForIidmIds = Parameter.readString(getFormat(), p, SOURCE_FOR_IIDM_ID_PARAMETER, defaultValueConfig);
        if (sourceForIidmIds.equalsIgnoreCase(SOURCE_FOR_IIDM_ID_MRID)) {
            options.setRemoveInitialUnderscoreForIdentifiers(true);
        } else if (sourceForIidmIds.equalsIgnoreCase(SOURCE_FOR_IIDM_ID_RDFID)) {
            options.setRemoveInitialUnderscoreForIdentifiers(false);
        }
        options.decodeEscapedIdentifiers(Parameter.readBoolean(getFormat(), p, DECODE_ESCAPED_IDENTIFIERS_PARAMETER, defaultValueConfig));
        return options;
    }

    @Override
    public void copy(ReadOnlyDataSource from, DataSource to) {
        Objects.requireNonNull(from);
        Objects.requireNonNull(to);
        try {
            CgmesOnDataSource fromCgmes = new CgmesOnDataSource(from);
            for (String name : fromCgmes.names()) {
                copyStream(from, to, name, name);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private ReadOnlyDataSource boundary(Properties p) {
        String location = Parameter.readString(
                getFormat(),
                p,
                boundaryLocationParameter,
                defaultValueConfig);
        if (location == null) {
            return null;
        }
        Path path = boundaryPath(location);
        if (path == null) {
            return null;
        }
        // Check that the Data Source has valid CGMES names
        ReadOnlyDataSource ds = new GenericReadOnlyDataSource(path);
        if ((new CgmesOnDataSource(ds)).names().isEmpty()) {
            return null;
        }
        return ds;
    }

    Path boundaryPath(String location) {
        Path path = null;
        // Check first if the location is present in the file system defined from the platform configuration
        Optional<Path> configDir = this.platformConfig.getConfigDir();
        if (configDir.isPresent()) {
            FileSystem configFileSystem = configDir.get().getFileSystem();
            if (configFileSystem != FileSystems.getDefault()) {
                path = configFileSystem.getPath(location);
                if (!Files.exists(path)) {
                    LOGGER.warn("Location of boundaries ({}) not found in config file system. An attempt to load boundaries from the default file system will be made", location);
                    path = null;
                }
            }
        }
        if (path == null) {
            path = Path.of(location);
            if (!Files.exists(path)) {
                LOGGER.warn("Location of boundaries ({}) not found in default file system. No attempt to load boundaries will be made", location);
            }
        }
        return path;
    }

    private String tripleStore(Properties p) {
        return Parameter.readString(
                getFormat(),
                p,
                POWSYBL_TRIPLESTORE_PARAMETER,
                defaultValueConfig);
    }

    private Conversion.Config config(Properties p) {
        Conversion.Config config = new Conversion.Config()
                .setConvertBoundary(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                CONVERT_BOUNDARY_PARAMETER,
                                defaultValueConfig))
                .setConvertSvInjections(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                CONVERT_SV_INJECTIONS_PARAMETER,
                                defaultValueConfig))
                .setCreateBusbarSectionForEveryConnectivityNode(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                CREATE_BUSBAR_SECTION_FOR_EVERY_CONNECTIVITY_NODE_PARAMETER,
                                defaultValueConfig))
                .setEnsureIdAliasUnicity(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                ENSURE_ID_ALIAS_UNICITY_PARAMETER,
                                defaultValueConfig))
                .setImportControlAreas(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                IMPORT_CONTROL_AREAS_PARAMETER,
                                defaultValueConfig))
                .setStoreCgmesModelAsNetworkExtension(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                STORE_CGMES_MODEL_AS_NETWORK_EXTENSION_PARAMETER,
                                defaultValueConfig))
                .setStoreCgmesConversionContextAsNetworkExtension(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                STORE_CGMES_CONVERSION_CONTEXT_AS_NETWORK_EXTENSION_PARAMETER,
                                defaultValueConfig))
                .setCreateActivePowerControlExtension(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                CREATE_ACTIVE_POWER_CONTROL_EXTENSION_PARAMETER,
                                defaultValueConfig))
                .createFictitiousSwitchesForDisconnectedTerminalsMode(FictitiousSwitchesCreationMode.valueOf(
                        Parameter.readString(
                                getFormat(),
                                p,
                                CREATE_FICTITIOUS_SWITCHES_FOR_DISCONNECTED_TERMINALS_MODE_PARAMETER,
                                defaultValueConfig)))
                .setImportNodeBreakerAsBusBreaker(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                IMPORT_NODE_BREAKER_AS_BUS_BREAKER_PARAMETER,
                                defaultValueConfig))
                .setDisconnectNetworkSideOfBoundaryLinesIfBoundaryIsDisconnected(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                DISCONNECT_BOUNDARY_LINE_IF_BOUNDARY_SIDE_IS_DISCONNECTED_PARAMETER,
                                defaultValueConfig))
                .setMissingPermanentLimitPercentage(
                        Parameter.readDouble(
                                getFormat(),
                                p,
                                MISSING_PERMANENT_LIMIT_PERCENTAGE_PARAMETER,
                                defaultValueConfig))
                .setCreateFictitiousVoltageLevelsForEveryNode(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                CREATE_FICTITIOUS_VOLTAGE_LEVEL_FOR_EVERY_NODE_PARAMETER,
                                defaultValueConfig))
                .setUsePreviousValuesDuringUpdate(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                USE_PREVIOUS_VALUES_DURING_UPDATE_PARAMETER,
                                defaultValueConfig))
                .setUpdateOnlyObjectsInFiles(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                UPDATE_ONLY_OBJECTS_IN_FILES_PARAMETER,
                                defaultValueConfig))
                .setRemovePropertiesAndAliasesAfterImport(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                REMOVE_PROPERTIES_AND_ALIASES_AFTER_IMPORT_PARAMETER,
                                defaultValueConfig))
                .setUseDetailedDcModel(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                USE_DETAILED_DC_MODEL_PARAMETER,
                                defaultValueConfig))
                .setSilenceFrequentIssuesWarnings(
                        Parameter.readBoolean(
                                getFormat(),
                                p,
                                SILENCE_FREQUENT_ISSUES_WARNINGS_PARAMETER,
                                defaultValueConfig));

        String namingStrategy = Parameter.readString(getFormat(), p, NAMING_STRATEGY_PARAMETER, defaultValueConfig);

        // Build the naming strategy with the default uuid namespace for creating name-based uuids
        // In fact, when using a naming strategy for CGMES import we should not need an uuid namespace,
        // because we won't be creating new UUIDs
        UUID uuidNamespace = CgmesExportContext.DEFAULT_UUID_NAMESPACE;
        config.setNamingStrategy(NamingStrategyFactory.create(namingStrategy, uuidNamespace));
        return config;
    }

    private List<CgmesImportPreProcessor> activatedPreProcessors(Properties p) {
        return Parameter
                .readStringList(getFormat(), p, preProcessorsParameter, defaultValueConfig)
                .stream()
                .filter(name -> {
                    boolean found = preProcessors.containsKey(name);
                    if (!found) {
                        LOGGER.warn("CGMES pre processor {} not found", name);
                    }
                    return found;
                })
                .map(preProcessors::get)
                .collect(Collectors.toList());
    }

    private List<CgmesImportPostProcessor> activatedPostProcessors(Properties p) {
        return Parameter
                .readStringList(getFormat(), p, postProcessorsParameter, defaultValueConfig)
                .stream()
                .filter(name -> {
                    boolean found = postProcessors.containsKey(name);
                    if (!found) {
                        LOGGER.warn("CGMES post processor {} not found", name);
                    }
                    return found;
                })
                .map(postProcessors::get)
                .collect(Collectors.toList());
    }

    private void copyStream(ReadOnlyDataSource from, DataSource to, String fromName, String toName) throws IOException {
        if (from.exists(fromName)) {
            try (InputStream is = from.newInputStream(fromName);
                 OutputStream os = to.newOutputStream(toName, false)) {
                ByteStreams.copy(is, os);
            }
        }
    }

    private static final String FORMAT = "CGMES";

    public static final String BOUNDARY_LOCATION = "iidm.import.cgmes.boundary-location";
    public static final String CONVERT_BOUNDARY = "iidm.import.cgmes.convert-boundary";
    public static final String CONVERT_SV_INJECTIONS = "iidm.import.cgmes.convert-sv-injections";
    public static final String CREATE_ACTIVE_POWER_CONTROL_EXTENSION = "iidm.import.cgmes.create-active-power-control-extension";
    public static final String CREATE_BUSBAR_SECTION_FOR_EVERY_CONNECTIVITY_NODE = "iidm.import.cgmes.create-busbar-section-for-every-connectivity-node";
    public static final String CREATE_FICTITIOUS_SWITCHES_FOR_DISCONNECTED_TERMINALS_MODE = "iidm.import.cgmes.create-fictitious-switches-for-disconnected-terminals-mode";
    public static final String DECODE_ESCAPED_IDENTIFIERS = "iidm.import.cgmes.decode-escaped-identifiers";
    public static final String ENSURE_ID_ALIAS_UNICITY = "iidm.import.cgmes.ensure-id-alias-unicity";
    public static final String IMPORT_CONTROL_AREAS = "iidm.import.cgmes.import-control-areas";
    public static final String NAMING_STRATEGY = "iidm.import.cgmes.naming-strategy";
    public static final String PRE_PROCESSORS = "iidm.import.cgmes.pre-processors";
    public static final String POST_PROCESSORS = "iidm.import.cgmes.post-processors";
    public static final String POWSYBL_TRIPLESTORE = "iidm.import.cgmes.powsybl-triplestore";
    public static final String SOURCE_FOR_IIDM_ID = "iidm.import.cgmes.source-for-iidm-id";
    public static final String STORE_CGMES_MODEL_AS_NETWORK_EXTENSION = "iidm.import.cgmes.store-cgmes-model-as-network-extension";
    public static final String STORE_CGMES_CONVERSION_CONTEXT_AS_NETWORK_EXTENSION = "iidm.import.cgmes.store-cgmes-conversion-context-as-network-extension";
    public static final String IMPORT_NODE_BREAKER_AS_BUS_BREAKER = "iidm.import.cgmes.import-node-breaker-as-bus-breaker";
    public static final String DISCONNECT_BOUNDARY_LINE_IF_BOUNDARY_SIDE_IS_DISCONNECTED = "iidm.import.cgmes.disconnect-boundary-line-if-boundary-side-is-disconnected";
    public static final String MISSING_PERMANENT_LIMIT_PERCENTAGE = "iidm.import.cgmes.missing-permanent-limit-percentage";
    public static final String IMPORT_CGM_WITH_SUBNETWORKS = "iidm.import.cgmes.cgm-with-subnetworks";
    public static final String IMPORT_CGM_WITH_SUBNETWORKS_DEFINED_BY = "iidm.import.cgmes.cgm-with-subnetworks-defined-by";
    public static final String IMPORT_CGM_WITH_SUBNETWORKS_THREAD_COUNT = "iidm.import.cgmes.cgm-with-subnetworks-thread-count";
    public static final String CREATE_FICTITIOUS_VOLTAGE_LEVEL_FOR_EVERY_NODE = "iidm.import.cgmes.create-fictitious-voltage-level-for-every-node";
    public static final String USE_PREVIOUS_VALUES_DURING_UPDATE = "iidm.import.cgmes.use-previous-values-during-update";
    public static final String UPDATE_ONLY_OBJECTS_IN_FILES = "iidm.import.cgmes.update-only-objects-in-files";
    public static final String REMOVE_PROPERTIES_AND_ALIASES_AFTER_IMPORT = "iidm.import.cgmes.remove-properties-and-aliases-after-import";
    public static final String USE_DETAILED_DC_MODEL = "iidm.import.cgmes.use-detailed-dc-model";
    public static final String SILENCE_FREQUENT_ISSUES_WARNINGS = "iidm.import.cgmes.silence-frequent-issues-warnings";
    public static final String DIFFERENCE_CONFLICT_BEHAVIOR = "iidm.import.cgmes.difference-conflict-behavior";

    public static final String SOURCE_FOR_IIDM_ID_MRID = "mRID";
    public static final String SOURCE_FOR_IIDM_ID_RDFID = "rdfID";

    private static final Parameter CONVERT_BOUNDARY_PARAMETER = new Parameter(
            CONVERT_BOUNDARY,
            ParameterType.BOOLEAN,
            "Convert boundary during import",
            Boolean.FALSE)
            .addAdditionalNames("convertBoundary");
    private static final Parameter CONVERT_SV_INJECTIONS_PARAMETER = new Parameter(
            CONVERT_SV_INJECTIONS,
            ParameterType.BOOLEAN,
            "Convert SV injections during import",
            Boolean.TRUE);
    private static final Parameter CREATE_BUSBAR_SECTION_FOR_EVERY_CONNECTIVITY_NODE_PARAMETER = new Parameter(
            CREATE_BUSBAR_SECTION_FOR_EVERY_CONNECTIVITY_NODE,
            ParameterType.BOOLEAN,
            "Create busbar section for every connectivity node",
            Boolean.FALSE)
            .addAdditionalNames("createBusbarSectionForEveryConnectivityNode");
    private static final Parameter ENSURE_ID_ALIAS_UNICITY_PARAMETER = new Parameter(
            ENSURE_ID_ALIAS_UNICITY,
            ParameterType.BOOLEAN,
            "Ensure IDs and aliases are unique",
            Boolean.FALSE);
    private static final Parameter NAMING_STRATEGY_PARAMETER = new Parameter(
            NAMING_STRATEGY,
            ParameterType.STRING,
            "Configure what type of naming strategy you want to use",
            NamingStrategyFactory.IDENTITY,
            new ArrayList<>(NamingStrategyFactory.LIST));
    private static final Parameter IMPORT_CONTROL_AREAS_PARAMETER = new Parameter(
            IMPORT_CONTROL_AREAS,
            ParameterType.BOOLEAN,
            "Import control areas",
            Boolean.TRUE);
    private static final Parameter POWSYBL_TRIPLESTORE_PARAMETER = new Parameter(
            POWSYBL_TRIPLESTORE,
            ParameterType.STRING,
            "The triplestore used during the import",
            TripleStoreFactory.defaultImplementation(),
            null,
            ParameterScope.TECHNICAL)
            .addAdditionalNames("powsyblTripleStore");
    private static final Parameter STORE_CGMES_CONVERSION_CONTEXT_AS_NETWORK_EXTENSION_PARAMETER = new Parameter(
            STORE_CGMES_CONVERSION_CONTEXT_AS_NETWORK_EXTENSION,
            ParameterType.BOOLEAN,
            "Store the CGMES-IIDM terminal mapping as a network extension",
            Boolean.FALSE);
    private static final Parameter CREATE_ACTIVE_POWER_CONTROL_EXTENSION_PARAMETER = new Parameter(
            CREATE_ACTIVE_POWER_CONTROL_EXTENSION,
            ParameterType.BOOLEAN,
            "Create active power control extension during import",
            Boolean.TRUE);
    private static final Parameter CREATE_FICTITIOUS_SWITCHES_FOR_DISCONNECTED_TERMINALS_MODE_PARAMETER = new Parameter(
            CREATE_FICTITIOUS_SWITCHES_FOR_DISCONNECTED_TERMINALS_MODE,
            ParameterType.STRING,
            "Defines in which case fictitious switches for disconnected terminals are created (relevant for node-breaker models only): always, always except for switches or never",
            FictitiousSwitchesCreationMode.ALWAYS.name(),
            Arrays.stream(FictitiousSwitchesCreationMode.values()).map(Enum::name).collect(Collectors.toList()));
    private static final Parameter STORE_CGMES_MODEL_AS_NETWORK_EXTENSION_PARAMETER = new Parameter(
            STORE_CGMES_MODEL_AS_NETWORK_EXTENSION,
            ParameterType.BOOLEAN,
            "Store the initial CGMES model as a network extension",
            Boolean.FALSE)
            .addAdditionalNames("storeCgmesModelAsNetworkExtension");
    private static final Parameter SOURCE_FOR_IIDM_ID_PARAMETER = new Parameter(
            SOURCE_FOR_IIDM_ID,
            ParameterType.STRING,
            "Source for IIDM identifiers",
            SOURCE_FOR_IIDM_ID_MRID,
            List.of(SOURCE_FOR_IIDM_ID_MRID, SOURCE_FOR_IIDM_ID_RDFID));
    private static final Parameter DECODE_ESCAPED_IDENTIFIERS_PARAMETER = new Parameter(
            DECODE_ESCAPED_IDENTIFIERS,
            ParameterType.BOOLEAN,
            "Decode escaped special characters in IDs",
            Boolean.TRUE);
    public static final Parameter IMPORT_NODE_BREAKER_AS_BUS_BREAKER_PARAMETER = new Parameter(
            IMPORT_NODE_BREAKER_AS_BUS_BREAKER,
            ParameterType.BOOLEAN,
            "Force import of CGMES node/breaker models as bus/breaker",
            Boolean.FALSE);
    public static final Parameter DISCONNECT_BOUNDARY_LINE_IF_BOUNDARY_SIDE_IS_DISCONNECTED_PARAMETER = new Parameter(
            DISCONNECT_BOUNDARY_LINE_IF_BOUNDARY_SIDE_IS_DISCONNECTED,
            ParameterType.BOOLEAN,
            "Force disconnection of boundary line network side if boundary side is disconnected",
            Boolean.TRUE);
    private static final Parameter IMPORT_CGM_WITH_SUBNETWORKS_PARAMETER = new Parameter(
            IMPORT_CGM_WITH_SUBNETWORKS,
            ParameterType.BOOLEAN,
            "Import CGM with subnetworks",
            Boolean.TRUE);
    private static final Parameter IMPORT_CGM_WITH_SUBNETWORKS_DEFINED_BY_PARAMETER = new Parameter(
            IMPORT_CGM_WITH_SUBNETWORKS_DEFINED_BY,
            ParameterType.STRING,
            "Choose how subnetworks from CGM must be imported: defined by filenames or by modeling authority",
            SubnetworkDefinedBy.MODELING_AUTHORITY.name(),
            Arrays.stream(SubnetworkDefinedBy.values()).map(Enum::name).collect(Collectors.toList()));
    private static final Parameter IMPORT_CGM_WITH_SUBNETWORKS_THREAD_COUNT_PARAMETER = new Parameter(
            IMPORT_CGM_WITH_SUBNETWORKS_THREAD_COUNT,
            ParameterType.INTEGER,
            "Number of threads used to import subnetworks of a CGM concurrently (1 = sequential import). " +
                    "Applicable only if iidm.import.cgmes.cgm-with-subnetworks parameter is set to true.",
            1);

    public static final Parameter MISSING_PERMANENT_LIMIT_PERCENTAGE_PARAMETER = new Parameter(
            MISSING_PERMANENT_LIMIT_PERCENTAGE,
            ParameterType.DOUBLE,
            "Percentage applied to lowest TATL limit to use as PATL when PATL is missing",
            100.);

    private static final Parameter CREATE_FICTITIOUS_VOLTAGE_LEVEL_FOR_EVERY_NODE_PARAMETER = new Parameter(
            CREATE_FICTITIOUS_VOLTAGE_LEVEL_FOR_EVERY_NODE,
            ParameterType.BOOLEAN,
            "Create fictitious voltage level for every node",
            Boolean.TRUE)
            .addAdditionalNames("createFictitiousVoltageLevelForEveryNode");

    private static final Parameter USE_PREVIOUS_VALUES_DURING_UPDATE_PARAMETER = new Parameter(
            USE_PREVIOUS_VALUES_DURING_UPDATE,
            ParameterType.BOOLEAN,
            "Use previous values (from a previous update) during the current update",
            Boolean.FALSE);

    private static final Parameter UPDATE_ONLY_OBJECTS_IN_FILES_PARAMETER = new Parameter(
            UPDATE_ONLY_OBJECTS_IN_FILES,
            ParameterType.BOOLEAN,
            "Update only the network elements of the objects in the files of the update",
            Boolean.FALSE);

    private static final Parameter REMOVE_PROPERTIES_AND_ALIASES_AFTER_IMPORT_PARAMETER = new Parameter(
            REMOVE_PROPERTIES_AND_ALIASES_AFTER_IMPORT,
            ParameterType.BOOLEAN,
            "Remove all properties and aliases after CGMES import",
            Boolean.FALSE);

    private static final Parameter USE_DETAILED_DC_MODEL_PARAMETER = new Parameter(
            USE_DETAILED_DC_MODEL,
            ParameterType.BOOLEAN,
            "Use detailed DC model",
            Boolean.FALSE);

    private static final Parameter SILENCE_FREQUENT_ISSUES_WARNINGS_PARAMETER = new Parameter(
            SILENCE_FREQUENT_ISSUES_WARNINGS,
            ParameterType.BOOLEAN,
            "Do not issue warning logs for frequent issues",
            Boolean.FALSE);

    private static final Parameter DIFFERENCE_CONFLICT_BEHAVIOR_PARAMETER = new Parameter(
            DIFFERENCE_CONFLICT_BEHAVIOR,
            ParameterType.STRING,
            "What to do with a conflict or an unsupported change in the update with a difference model: fail or ignore it",
            UnsupportedChangeBehavior.FAIL.name(),
            Arrays.stream(UnsupportedChangeBehavior.values()).map(Enum::name).collect(Collectors.toList()));

    private static final List<Parameter> STATIC_PARAMETERS = List.of(
            CONVERT_BOUNDARY_PARAMETER,
            CONVERT_SV_INJECTIONS_PARAMETER,
            CREATE_BUSBAR_SECTION_FOR_EVERY_CONNECTIVITY_NODE_PARAMETER,
            ENSURE_ID_ALIAS_UNICITY_PARAMETER,
            NAMING_STRATEGY_PARAMETER,
            IMPORT_CONTROL_AREAS_PARAMETER,
            POWSYBL_TRIPLESTORE_PARAMETER,
            SOURCE_FOR_IIDM_ID_PARAMETER,
            STORE_CGMES_CONVERSION_CONTEXT_AS_NETWORK_EXTENSION_PARAMETER,
            STORE_CGMES_MODEL_AS_NETWORK_EXTENSION_PARAMETER,
            CREATE_ACTIVE_POWER_CONTROL_EXTENSION_PARAMETER,
            DECODE_ESCAPED_IDENTIFIERS_PARAMETER,
            CREATE_FICTITIOUS_SWITCHES_FOR_DISCONNECTED_TERMINALS_MODE_PARAMETER,
            IMPORT_NODE_BREAKER_AS_BUS_BREAKER_PARAMETER,
            DISCONNECT_BOUNDARY_LINE_IF_BOUNDARY_SIDE_IS_DISCONNECTED_PARAMETER,
            IMPORT_CGM_WITH_SUBNETWORKS_PARAMETER,
            IMPORT_CGM_WITH_SUBNETWORKS_DEFINED_BY_PARAMETER,
            IMPORT_CGM_WITH_SUBNETWORKS_THREAD_COUNT_PARAMETER,
            MISSING_PERMANENT_LIMIT_PERCENTAGE_PARAMETER,
            CREATE_FICTITIOUS_VOLTAGE_LEVEL_FOR_EVERY_NODE_PARAMETER,
            USE_PREVIOUS_VALUES_DURING_UPDATE_PARAMETER,
            UPDATE_ONLY_OBJECTS_IN_FILES_PARAMETER,
            REMOVE_PROPERTIES_AND_ALIASES_AFTER_IMPORT_PARAMETER,
            USE_DETAILED_DC_MODEL_PARAMETER,
            SILENCE_FREQUENT_ISSUES_WARNINGS_PARAMETER,
            DIFFERENCE_CONFLICT_BEHAVIOR_PARAMETER);

    private final Parameter boundaryLocationParameter;
    private final Parameter preProcessorsParameter;
    private final Parameter postProcessorsParameter;
    private final Map<String, CgmesImportPostProcessor> postProcessors;
    private final Map<String, CgmesImportPreProcessor> preProcessors;
    private final ParameterDefaultValueConfig defaultValueConfig;

    private final PlatformConfig platformConfig;

    private static final Logger LOGGER = LoggerFactory.getLogger(CgmesImport.class);
}
