# Export

There are two main use-cases supported:
 * Export IGM (Individual Grid Model) instance files. There is a single network and a unique CGMES modeling authority.
 * Export CGM (Common Grid Model) instance files. A network composed of multiple subnetworks, where each subnetwork is an IGM.

In both cases, the metadata model information in the exported files is built from metadata information read from the input files and stored in IIDM or received through parameters.
Information received through parameters takes precedence over information available from original metadata models.

For a quick CGM export, the user may rely on the parameter **iidm.export.cgmes.cgm_export** to write in a single export multiple updated SSH files (one for each IGM) and a single SV for the whole common grid model. 
It is also possible to export a TP (Topology) profile file for each IGM or for the CGM during a quick export. This is controlled by the parameter **iidm.export.cgmes.cgm-export-with-tp**. 
Specifics about these options are explained in the section [below](#cgm-common-grid-model-quick-export).
If you need complete control over the exported files in a CGM scenario, you may prefer to iterate through the subnetworks and make multiple calls to the export function. This is described in detail in the section [below](#cgm-common-grid-model-manual-export).

Please note that when exporting equipment, PowSyBl always uses the CGMES node/breaker level of detail, without considering the topology
level of the PowSyBl network.

The user can specify the profiles to be exported using the parameter **iidm.export.cgmes.profiles**. The list of currently supported export instance files are: EQ, SSH, SV, TP.

If the IIDM network has at least one voltage level with node/breaker topology level, and the SSH or SV is requested in the export, and the TP is not requested, an error will be logged, as there could be missing references in the SSH, SV files to Topological Nodes calculated automatically by IIDM that are not present in the output.

If the dependencies have to be updated automatically (see parameter **iidm.export.cgmes.update-dependencies** below), the exported instance files will contain metadata models where:
* TP and SSH depend on EQ.
* SV depends on TP and SSH.
* EQ depends on EQ_BD (if present). EQ_BD is the profile for the boundary equipment definitions.
* SV depends on TP_BD (if present). TP_BD is the profile for the boundary topology. Only for CGMES 2.4.

The output filenames will follow the pattern `<baseName>_<profile>.xml`. The basename is determined from the parameters, or the basename of the export data source or the main network name.

(cgmes-cgm-quick-export)=
## CGM (Common Grid Model) quick export

When exporting a CGM, we need an IIDM network (CGM) that contains multiple subnetworks (one for each IGM).
By default, only the CGMES instance files corresponding to SSH and SV profiles are exported:
an updated SSH file for every subnetwork (for every IGM) and a single SV file for the main network that represents the CGM.
Optionally, a TP file can also be exported, either for the whole CGM or for each IGM, by setting the parameter **iidm.export.cgmes.cgm-export-with-tp** to 
"CGM" or "IGM". An empty string will be considered as no TP file will be exported. This can be useful when the voltage levels of the CGM 
have a `NODE_BREAKER` topology as the CGM TP profile is an output of the topology processing.

When exporting, it is verified that the main network and all subnetworks have the same scenario time (network case date). If they are different, an error is logged.

If a version number is given as a parameter, it is used for the exported files. If not, the versions of the input CGM SV and IGM SSHs are obtained from their metadata, and their maximum value calculated. The output version is then set to 1 + this maximum value.

The quick CGM export will always write updated SSH files for IGMs and a single SV for the CGM. The parameter for selecting which profiles to export is ignored in this kind of export.

If the dependencies have to be updated automatically (see parameter **iidm.export.cgmes.update-dependencies** below), the exported instance files will contain metadata models where:
* Updated SSH for IGMs supersedes the original ones and depends on the original EQ from IGMs.
* If exported, updated TP(s) depends on the original EQ from IGMs and TP_BD. The updated TP for IGMs supersedes the original ones.
* Updated SV for the CGM depends on the updated SSH from IGMs and on the original TP and TP_BD from IGMs.

The filenames of the exported instance files will follow the pattern:
* For the CGM SV: `<basename>_SV.xml`.
* For the IGM SSHs: `<basename>_<IGM name>_SSH.xml`. The IGM name is built from the country code of the first substation or the IIDM name if no country is present.
* For the IGM TPs: `<basename>_<IGM name>_TP.xml`. The IGM name is built from the country code of the first substation or the IIDM name if no country is present.
* For the CGM TPs: `<basename>_TP.xml`.

The basename is determined from the parameters, or the basename of the export data source or the main network name.

As an example, you can export one of the test configurations that have been provided by ENTSO-E. It is available in the cgmes-conformity module of the powsybl-core repository. If you run the following code:

```java
Network cgmNetwork = Network.read(CgmesConformity1Catalog.microGridBaseCaseAssembled().dataSource());

Properties exportParams = new Properties();
exportParams.put(CgmesExport.EXPORT_BOUNDARY_POWER_FLOWS, true);
exportParams.put(CgmesExport.NAMING_STRATEGY, "cgmes");
exportParams.put(CgmesExport.CGM_EXPORT, true);
exportParams.put(CgmesExport.UPDATE_DEPENDENCIES, true);
exportParams.put(CgmesExport.MODELING_AUTHORITY_SET, "MAS1");

cgmNetwork.write("CGMES", exportParams, new FileDataSource(Path.of("/exampleFolder"), "exampleBase"));
```

You will obtain the following files in your `exampleFolder`:

```
exampleBase_BE_SSH.xml
exampleBase_NL_SSH.xml
exampleBase_SV.xml
```

where the updated SSH files will supersede the original ones and depend on the original EQs, and the SV will contain the correct dependencies of new SSH and original TPs and TP_BD.

(cgmes-cgm-manual-export)=
## CGM (Common Grid Model) manual export

If you want to intervene in how the updated IGM SSH files or the CGM SV are exported, you can make multiple calls to the CGMES export function.

You can use the following code for reference:

```java
Network cgmNetwork = Network.read(CgmesConformity1Catalog.microGridBaseCaseAssembled().dataSource());

// We decide which version we want to export
int exportedVersion = 18;

// Common export parameters
Properties exportParams = new Properties();
exportParams.put(CgmesExport.EXPORT_BOUNDARY_POWER_FLOWS, true);
exportParams.put(CgmesExport.NAMING_STRATEGY, "cgmes");
// We do not want a quick CGM export
exportParams.put(CgmesExport.CGM_EXPORT, false);
exportParams.put(CgmesExport.UPDATE_DEPENDENCIES, false);

Path outputPath = Path.of("/manualExampleFolder");
String basename = "manualExampleBasename";

// For each subnetwork, prepare the metadata for SSH and export it
for (Network n : cgmNetwork.getSubnetworks()) {
    String country = n.getSubstations().iterator().next().getCountry().orElseThrow().toString();
    CgmesMetadataModel sshModel = n.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow();
        sshModel.clearDependencies()
                .addDependentOn("myDependency")
                .addSupersedes("mySupersede")
                .setVersion(exportedVersion)
                .setModelingAuthoritySet("myModellingAuthority");
        exportParams.put(CgmesExport.PROFILES, List.of("SSH"));
    n.write("CGMES", exportParams, new FileDataSource(outputPath, basename + "_" + country));
}

// In the main network, CREATE the metadata for SV and export it
cgmNetwork.newExtension(CgmesMetadataModelsAdder.class)
    .newModel()
        .setSubset(CgmesSubset.STATE_VARIABLES)
        .addProfile("http://entsoe.eu/CIM/StateVariables/4/1")
        .setId("mySvId")
        .setVersion(exportedVersion)
        .setModelingAuthoritySet("myModellinAuthority")
        .addDependentOn("mySvDependency1")
        .addDependentOn("mySvDependency2")
    .add()
    .add();
exportParams.put(CgmesExport.PROFILES, List.of("SV"));
cgmNetwork.write("CGMES", exportParams, new FileDataSource(outputPath, basename));
```

The file `manualExampleBasename_BE_SSH.xml` inside `/manualExampleFolder` will have the following contents for the metadata:

```xml
...
<md:Model.description>CGMES Conformity Assessment ...</md:Model.description>
<md:Model.version>18</md:Model.version>
<md:Model.DependentOn rdf:resource="myDependency"/>
<md:Model.Supersedes rdf:resource="mySupersede"/>
<md:Model.profile>http://entsoe.eu/CIM/SteadyStateHypothesis/1/1</md:Model.profile>
<md:Model.modelingAuthoritySet>myModellingAuthority</md:Model.modelingAuthoritySet>
...
```

And the file `manualExampleBasename_SV.xml` will contain:

```xml
...
<md:Model.version>18</md:Model.version>
<md:Model.DependentOn rdf:resource="mySvDependency1"/>
<md:Model.DependentOn rdf:resource="mySvDependency2"/>
<md:Model.profile>http://entsoe.eu/CIM/StateVariables/4/1</md:Model.profile>
<md:Model.modelingAuthoritySet>myModelingAuthority</md:Model.modelingAuthoritySet>
...
```

Remember that, in addition to setting the info for metadata models in the IIDM extensions, you could also rely on parameters passed to the export methods.

(cgmes-partial-ssh-export)=
## Partial SSH export

A partial SSH file contains the SSH data of a subset of the network only.
A process that has loaded the same base model can apply it with the network update, and it does not have to read the full network again.

### Export of a subset of the network

To export a partial SSH file, set the exported identifiables in the export context. This makes the SSH export partial:

```java
CgmesExportContext context = new CgmesExportContext(network)
    .setSshExportedIdentifiables(List.of(network.getGenerator("GEN"), network.getLoad("LOAD")));
try (OutputStream os = Files.newOutputStream(Path.of("partial_SSH.xml"))) {
    XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
    SteadyStateHypothesisExport.write(network, writer, context);
}
```

The partial SSH file has the same header as a full SSH file. Its content obeys these rules:
- Each exported identifiable writes all its SSH objects, with the same values as the full SSH export.
- Each connectable also writes the SSH data of its terminals.
- If two exported identifiables write the same CGMES object, the file contains this object only once.
- The identifiables without SSH data are ignored, for example the network, the substations and the voltage levels.
- If there is no exported identifiable, the file contains only the header.

The full SSH export ignores the exported identifiables.

The following table gives the CGMES objects of each kind of identifiable:

| Identifiable                          | CGMES objects in the partial SSH                                                                                                   |
|---------------------------------------|------------------------------------------------------------------------------------------------------------------------------------|
| Load                                  | `EnergyConsumer` (or one of its subclasses), `AsynchronousMachine` or `EnergySource`                                               |
| Generator                             | `SynchronousMachine`, `ExternalNetworkInjection` or `EquivalentInjection`, its regulating control (if it has one), its generating unit (if it has a participation factor) |
| Battery                               | `SynchronousMachine`, its generating unit (if it has a participation factor)                                                       |
| Shunt compensator                     | `ShuntCompensator` (except an `EquivalentShunt`), its regulating control                                                           |
| Static var compensator                | `StaticVarCompensator`, its regulating control                                                                                     |
| Two or three windings transformer     | Its tap changers and their tap changer controls                                                                                    |
| Boundary line                         | The `EquivalentInjection` at the boundary, its terminal and the terminal at the boundary side                                     |
| Tie line                              | The objects of its two boundary lines                                                                                              |
| HVDC converter station                | `CsConverter` or `VsConverter`                                                                                                     |
| HVDC line                             | The two converters and the DC terminals of the HVDC link                                                                           |
| AC/DC converter (detailed DC model)   | `CsConverter` or `VsConverter`, its DC terminals                                                                                   |
| Other DC equipment, DC switch         | Its DC terminals                                                                                                                   |
| Switch                                | The switch and its two terminals                                                                                                   |
| Area                                  | `ControlArea`, if the area type is `Interchange`                                                                                   |
| Bus of a bus-breaker voltage level    | Its fictitious injection and the terminal of this injection; the busbar section terminals recorded at import, if the export does not write the EQ |

The partial SSH export supports node-breaker and bus-breaker networks.

### Shared regulating controls

In CGMES, more than one equipment can refer to the same `RegulatingControl`.
For example, in the CGMES 3 SmallGrid test case, a `SynchronousMachine` and a `LinearShuntCompensator` share one regulating control.
In IIDM, each of these equipment has its own voltage regulation, with its own target value.

The partial SSH export writes a shared regulating control with the values of all its holders in the network, and not only with the values of the exported holders.
Thus, the regulating control in the partial SSH is the same as the regulating control in a full SSH:
- `enabled` is true if at least one holder regulates.
- `discrete` is true if at least one holder is discrete (a shunt compensator or a tap changer).
- `targetValue` and `targetValueUnitMultiplier` are the values of the holders.
- `targetDeadband` is the deadband of the discrete holders.

One `RegulatingControl` has one target value and one target deadband.
If the holders do not agree, the partial SSH can not express the IIDM network, and the export fails with an exception before it writes the header:
- The holders have different target values, or different units for their target values.
- The discrete holders have different target deadbands.

For example, if you change the target voltage of the generator of the CGMES 3 SmallGrid shared control, and you do not change the target voltage of the shunt compensator, the partial export of the shunt compensator fails.
To export the change, give the same target value to all the holders of the regulating control.

The same failure can occur after `applySolvedValues()`. This method sets the target voltage of a generator to its solved voltage.
A generator at its reactive limit does not reach its target voltage, so its new target value can be different from the target values of the other holders.

The full SSH export does not make this check: for a shared regulating control, it writes the target value of the first holder.

### Export of the recorded changes

A `NetworkEventRecorder` records the changes of a network.
`SshExportedIdentifiables.fromEvents` gives the identifiables that these changes modify.
Use them as the exported identifiables of a partial SSH export:

```java
NetworkEventRecorder recorder = new NetworkEventRecorder();
network.addListener(recorder);
network.getLoad("LOAD").setP0(600.0);
network.getGenerator("GEN").setTargetP(610.0);
network.removeListener(recorder);

Set<Identifiable<?>> changed = SshExportedIdentifiables.fromEvents(network, recorder.getEvents(), UnsupportedChangeBehavior.FAIL);
CgmesExportContext context = new CgmesExportContext(network)
    .setSshExportedIdentifiables(changed);
try (OutputStream os = Files.newOutputStream(Path.of("partial_SSH.xml"))) {
    XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
    SteadyStateHypothesisExport.write(network, writer, context);
}
```

The identifiables obey these rules:
- Each changed identifiable is given only once, in the order of its first change.
- The export reads the values from the network, not from the events. If you change the same value more than once, the partial SSH contains only the last value.
- The exported variant is the working variant of the network. A change recorded on another variant is an unsupported change.
- The events that do not change the network state are skipped, for example the creation of a variant.

The `UnsupportedChangeBehavior` tells what to do with a change that a partial SSH can not contain:
- `FAIL`: throw an exception at the first unsupported change. Use it when a change must never be lost.
- `IGNORE`: log a warning for each unsupported change, and leave it out of the export.

### Supported changes

A change is supported only if the SSH data of its identifiable contains the changed value.
The following table gives the supported changes of each kind of identifiable:

| Identifiable                          | Supported changes                                                                                       |
|---------------------------------------|---------------------------------------------------------------------------------------------------------|
| Switch, DC switch                     | Open or closed                                                                                          |
| Load                                  | `p0`, `q0`                                                                                              |
| Generator                             | Target active power, local target reactive power and voltage, regulation status, regulation target value |
| Battery                               | Target active power, local target reactive power, regulation status                                     |
| Shunt compensator                     | Section count, local target voltage, regulation status, regulation target value and target deadband     |
| Static var compensator                | Local target reactive power and voltage, regulation status, regulation target value                     |
| VSC converter station                 | Local target reactive power and voltage, regulation target value and mode                               |
| LCC converter station                 | Power factor                                                                                            |
| HVDC line                             | Active power setpoint, converters mode                                                                  |
| VSC converter (detailed DC model)     | Target active power and DC voltage, control mode, local targets, regulation target value and mode       |
| LCC converter (detailed DC model)     | Target active power and DC voltage, control mode                                                        |
| Two or three windings transformer     | Tap position, regulation status, regulation value or target value, and target deadband of its tap changers |
| Boundary line                         | `p0`, `q0`, target voltage and voltage regulation status of its generation                              |
| Area                                  | Interchange target                                                                                      |
| Connectable                           | Connection and disconnection of its terminals and DC terminals                                          |
| Generator, battery                    | Creation of the `ActivePowerControl` and `ReferencePriorities` extensions, participation factor, reference priority |

`SshExportedIdentifiables.capabilities()` gives the same supported changes as a map, for a tool that must read them.
The key is the name of an IIDM type, for example `Generator`, or the name of an extension.
The value is the set of the attributes of the events, for example `targetP`, and `connected` for all the connection attributes of the terminals.

The SSH contains the local target voltage only as the target value of a local voltage regulation.
Thus a change of the local target voltage is supported only if the equipment has a voltage regulation in voltage mode, without a regulating terminal.
A generator imported from an `EquivalentInjection` is an exception: its SSH data always contains its local target voltage.
The SSH has no droop: when an `ActivePowerControl` is created, the receiver gets its participation factor, but not its droop.

The other changes are unsupported, for example:
- The creation or the removal of an identifiable.
- A change of equipment data that no EQ difference supports, for example the maximum active power of a generator.
- A change of a property.
- The removal of an extension, or a change of the droop of an `ActivePowerControl`.
- A change of the target deadband or of the slope of a generator regulation: the SSH writes a deadband only for the discrete regulations.
- A change of the regulation mode, except for a VSC converter: for the other equipment, the regulation mode is equipment data.
- A change of the target active or reactive power of the generation of a boundary line.
- A change of the local target voltage of an equipment without a voltage regulation, or with a remote voltage regulation.
- A change of the regulation status of a VSC converter station: the SSH has no regulation status for it.
- A change of the fictitious injection of a bus: in a network imported from CGMES, it is a new equipment.

The export skips a change that an [EQ difference](#cgmes-eq-difference-export) supports, for example the resistance of a line.

A change that IIDM does not notify is not in the recorded events, so the partial SSH does not contain it.

### Header and CGMES objects

The header of a partial SSH file is the header of a full SSH file. The export context sets these values of the header:
- `setModelDescription`, `setModelVersion` and `setModelingAuthoritySet`: the description, the version and the modeling authority set.
- `setScenarioTime`: the scenario time.
- `setModelCreated`: the creation time. If you do not set it, the header contains the time of the export. This value applies to all the exported models.

To set the other values of the header, for example the model id, the dependencies or the superseded models, give the model to the export:

```java
context.setModelVersion(String.valueOf(previousSshModelVersion + 1));
CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
model.clearSupersedes();
model.addSupersedes(previousSshModelId);
SteadyStateHypothesisExport.write(network, writer, context, model);
```

`SteadyStateHypothesisExport.export` sends the CGMES objects of the export to a `CgmesObjectSink`, without XML.
The sink receives the objects that `write` writes, in the same order. In a partial SSH export, it receives each object only once.
Each object has a subject, a type and properties.
`CgmesObject.statements` gives the same data as RDF statements (subject, predicate, object), with one `rdf:type` statement for each object.
Use the objects or the statements to give the changes to a tool that does not read XML:

```java
List<CgmesObject> objects = new ArrayList<>();
SteadyStateHypothesisExport.export(network, objects::add, context);
List<CgmesStatement> statements = objects.stream().flatMap(o -> o.statements().stream()).toList();
```

To write these objects as an SSH file, give them to `SteadyStateHypothesisWriter.writeObjects`, with the model of the header.
The file is the same as the file of `write`, and the export runs only once.
You can also write a subset of the objects:

```java
new SteadyStateHypothesisWriter(writer, context).writeObjects(network, model, objects);
```

To write a partial SSH file from statements made by another tool, without a recorder, give them to the context instead of the exported identifiables.
`SteadyStateHypothesisExport.export` and `write` then use the objects of `CgmesObject.fromStatements`, with no data of the network:

```java
CgmesExportContext context = new CgmesExportContext(network).setSshStatements(statements);
SteadyStateHypothesisExport.write(network, writer, context, model);
```

- Each subject must have one `rdf:type` statement, which gives its class.
- The file contains only the given properties. Give all the SSH properties of each object, as `SteadyStateHypothesisExport.export` does.
  The network update reads some properties together, for example `p` and `q`, and ignores the two values if one of them is missing.
- A context has only one input of the changes: `setSshStatements` fails if the exported identifiables are set, and the reverse.

### Apply a partial SSH file

The receiver applies a partial SSH file with the network update.
Set the import parameter **iidm.import.cgmes.use-previous-values-during-update** to `true`, so that the network keeps its current values for all the data that the partial SSH file does not contain:

```java
Properties properties = new Properties();
properties.put(CgmesImport.USE_PREVIOUS_VALUES_DURING_UPDATE, "true");
network.update(new GenericReadOnlyDataSource(directory, "partial"), properties);
```

(cgmes-ssh-difference-export)=
## SSH difference export

An SSH difference file contains the recorded changes of a network as a difference model (IEC 61970-552).
For each changed CGMES object, it gives the SSH data before the changes (the reverse differences) and after the changes (the forward differences).
A receiver that has the SSH data before the changes removes the reverse differences and adds the forward differences.

Here "SSH" is the profile of the data, not a type of file. Both exports write SSH data, in two types of files:
- A [partial SSH file](#cgmes-partial-ssh-export) is a full model (`md:FullModel`). It contains the SSH data of the changed objects after the changes.
- An SSH difference file is a difference model (`dm:DifferenceModel`). It contains the SSH data of the changed objects before and after the changes.

### Export of the recorded changes

To export an SSH difference file, set the recorded events in the export context. This makes the SSH export a difference:

```java
NetworkEventRecorder recorder = new NetworkEventRecorder();
network.addListener(recorder);
network.getLoad("LOAD").setP0(610.0);
network.removeListener(recorder);

CgmesExportContext context = new CgmesExportContext(network)
    .setSshDifferenceEvents(recorder.getEvents(), UnsupportedChangeBehavior.FAIL);
context.setModelVersion(String.valueOf(previousSshModelVersion + 1));
CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
model.clearSupersedes();
model.addSupersedes(previousSshModelId);
try (OutputStream os = Files.newOutputStream(Path.of("difference_SSH.xml"))) {
    XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
    SteadyStateHypothesisExport.write(network, writer, context, model);
}
```

The file contains a `dm:DifferenceModel` with the header of the model, then the reverse and the forward differences:

```xml
<dm:DifferenceModel rdf:about="urn:uuid:...">
    <md:Model.scenarioTime>...</md:Model.scenarioTime>
    ...
    <md:Model.Supersedes rdf:resource="urn:uuid:..."/>
    <md:Model.profile>http://entsoe.eu/CIM/SteadyStateHypothesis/1/1</md:Model.profile>
    <md:Model.modelingAuthoritySet>...</md:Model.modelingAuthoritySet>
    <dm:reverseDifferences rdf:parseType="Statements">
        <rdf:Description rdf:about="#_LOAD">
            <cim:EnergyConsumer.p>600</cim:EnergyConsumer.p>
            <cim:EnergyConsumer.q>200</cim:EnergyConsumer.q>
        </rdf:Description>
    </dm:reverseDifferences>
    <dm:forwardDifferences rdf:parseType="Statements">
        <rdf:Description rdf:about="#_LOAD">
            <cim:EnergyConsumer.p>610</cim:EnergyConsumer.p>
            <cim:EnergyConsumer.q>200</cim:EnergyConsumer.q>
        </rdf:Description>
    </dm:forwardDifferences>
</dm:DifferenceModel>
```

The difference obeys these rules:
- The changed identifiables are the ones of `SshExportedIdentifiables.fromEvents`, as in a [partial SSH export](#cgmes-partial-ssh-export).
- For each CGMES object of these identifiables, the forward difference is the object of the network now, with the same values as the partial SSH export.
- The reverse difference is the same object before the changes. Each IIDM value takes the old value of its first event, or its value in the network if it has no event.
- Each difference contains all the properties of the object, without its class: a change does not change the class of an object.
- An object that is equal before and after the changes is not in the difference. Thus a change and its undo give an empty difference.
- The exported variant is the working variant of the network. The events of the working variant and the events with no variant are used.
- The export reads the network and the events. It does not change the network.

The header of the difference is the header of the given model, with the same values as the header of a partial SSH file.
Set its id, its superseded model and its dependencies before the call, as shown in the example.
The export fails if the header has no superseded model, because a receiver applies a difference only on the model that it supersedes.

`SteadyStateHypothesisExport.write` calculates the difference before it writes the header. If the export fails, it writes nothing.

### Unsupported changes in a difference

A difference supports the [supported changes](#supported-changes) of a partial SSH export.
`UnsupportedChangeBehavior` tells what to do with the other changes, as in a partial SSH export:
- `FAIL`: throw an exception at the first unsupported change.
- `IGNORE`: log a warning for each unsupported change, and leave it out of the export.

With `IGNORE`, an ignored change is not in the difference, but the reverse difference still uses its old value.
For example, if you change the minimum active power and the target active power of a generator, the difference contains the change of the target active power.
Its reverse difference has the `operatingMode` that the generator had with the old minimum active power.
The generator is in the reverse and in the forward differences, with all its properties and without its class.
Thus the receiver reads a modification of the `operatingMode`, not an addition or a removal of an object:
in a difference model, an added object is only in the forward differences, and a removed object is only in the reverse differences, each with its class.

A difference cannot contain an identifiable in these cases:
- An old value that the identifiable needs is unknown: the old value of the event is null, or the changes created an extension whose data did not exist before. For example, the changes create the `ActivePowerControl` of a generator that has no normal participation factor: the generating unit did not exist before the changes.
- The changes add or remove a CGMES object of the identifiable. For example, a change of the maximum active power makes a condenser a generator, so its generating unit exists only after the changes. A difference model can contain added or removed objects, but this export does not write them.

`UnsupportedChangeBehavior` also applies to these identifiables: `FAIL` throws an exception, and `IGNORE` leaves the identifiable out of the difference.

### Difference objects

`SteadyStateHypothesisExport.exportDifference` gives the difference as a `CgmesDifference`, without XML.
`SteadyStateHypothesisExport.write` writes the same difference.
A `CgmesDifference` contains one `CgmesObjectChange` for each changed object: its object before and after the changes.
Use the objects or the statements to give the changes to a tool that does not read XML:

```java
CgmesDifference difference = SteadyStateHypothesisExport.exportDifference(network, context);
List<CgmesStatement> reverse = difference.reverseStatements();
List<CgmesStatement> forward = difference.forwardStatements();
```

To write this difference as an SSH difference file, give it to `SteadyStateHypothesisWriter.writeDifference`, with the model of the header.
The file is the same as the file of `write`, and the difference is calculated only once.
You can also write a difference that you build or filter. As in `write`, the export fails if the header has no superseded model:

```java
new SteadyStateHypothesisWriter(writer, context).writeDifference(network, model, difference);
```

### Difference of statements

To export the difference of reverse and forward statements made by another tool, without a recorder, give them to the context instead of the events.
`SteadyStateHypothesisExport.exportDifference` and `write` then use the statements:

```java
CgmesExportContext context = new CgmesExportContext(network)
    .setSshDifferenceStatements(reverse, forward, UnsupportedChangeBehavior.FAIL);
SteadyStateHypothesisExport.write(network, writer, context, model);
```

- The statements need no `rdf:type`. The class of each subject is the class of its object in the partial SSH export of the network,
  with a default `CgmesExportContext` of the network.
- A property that the statements do not give gets the value of the network on the two sides. Thus the objects are complete, as in `exportDifference`.
  The network can be in the state before or after the changes: a property that does not change has the same value in the two states.
- Each forward value must have its reverse value, and each reverse value its forward value.
- An object that is the same before and after the changes is not in the difference.
- A context has only one input of the changes: `setSshDifferenceStatements` fails if the events or another input are set, and the reverse.

The difference supports only the objects and the properties that the partial SSH export writes,
with one value for each property, as a literal or a resource as the export writes it.
It does not support an added or a removed object.
`UnsupportedChangeBehavior` applies to the other content: `FAIL` throws an exception, and `IGNORE` leaves the subject out of the difference.
The statements of `CgmesDifference.reverseStatements` and `forwardStatements` give the same difference, if the export of this difference used a default `CgmesExportContext`.

(cgmes-eq-difference-export)=
## EQ difference export

An EQ difference file contains the recorded changes of some EQ values of a network as a difference model (IEC 61970-552):
the impedances of the branches, the values of the operational limits and the voltage limits of the voltage levels.
As in an [SSH difference file](#cgmes-ssh-difference-export), each changed CGMES object has its EQ data before the changes (the reverse differences) and after the changes (the forward differences).
There is no partial EQ export.

### Export of the recorded changes of the EQ

To export an EQ difference file, set the recorded events in the export context. This makes the EQ export a difference:

```java
NetworkEventRecorder recorder = new NetworkEventRecorder();
network.addListener(recorder);
network.getLine("NHV1_NHV2_1").setR(4.0);
network.removeListener(recorder);

CgmesExportContext context = new CgmesExportContext(network)
    .setEqDifferenceEvents(recorder.getEvents(), UnsupportedChangeBehavior.FAIL);
CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.EQUIPMENT, context, true, true);
model.clearSupersedes();
model.addSupersedes(previousEqModelId);
try (OutputStream os = Files.newOutputStream(Path.of("difference_EQ.xml"))) {
    XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
    EquipmentExport.write(network, writer, context, model);
}
```

The file contains a `dm:DifferenceModel` with the header of the model, then the reverse and the forward differences:

```xml
<dm:DifferenceModel rdf:about="urn:uuid:...">
    ...
    <md:Model.Supersedes rdf:resource="urn:uuid:..."/>
    <md:Model.profile>http://entsoe.eu/CIM/EquipmentCore/3/1</md:Model.profile>
    <md:Model.modelingAuthoritySet>...</md:Model.modelingAuthoritySet>
    <dm:reverseDifferences rdf:parseType="Statements">
        <rdf:Description rdf:about="#_NHV1_NHV2_1">
            <cim:ACLineSegment.r>3</cim:ACLineSegment.r>
            <cim:ACLineSegment.x>33</cim:ACLineSegment.x>
            <cim:ACLineSegment.bch>0.000386</cim:ACLineSegment.bch>
        </rdf:Description>
    </dm:reverseDifferences>
    <dm:forwardDifferences rdf:parseType="Statements">
        <rdf:Description rdf:about="#_NHV1_NHV2_1">
            <cim:ACLineSegment.r>4</cim:ACLineSegment.r>
            <cim:ACLineSegment.x>33</cim:ACLineSegment.x>
            <cim:ACLineSegment.bch>0.000386</cim:ACLineSegment.bch>
        </rdf:Description>
    </dm:forwardDifferences>
</dm:DifferenceModel>
```

The difference obeys these rules:
- The changed identifiables are the ones of `EqExportedIdentifiables.fromEvents`.
- For each changed identifiable, the difference contains the EQ objects that contain the supported values: `ACLineSegment`, `PowerTransformerEnd`, `VoltageLevel`, and the limit values (`CurrentLimit`, `ActivePowerLimit` and `ApparentPowerLimit`).
- The forward difference is the object of the network now, with the same values as the full EQ export.
- The reverse difference is the same object before the changes. Each IIDM value takes the old value of its first event, or its value in the network if it has no event.
- Each difference contains the supported values of the object and, for a limit value, its name, its set and its type, without its class.
  `ACLineSegment.gch` is in the difference only if it is not zero, and a voltage limit only if it is defined, as in the full EQ export.
- An object that is equal before and after the changes is not in the difference.
- The EQ data does not depend on the variant. A change recorded on another variant than the working variant is an unsupported change.

The header of the difference is the header of the given model.
Set its id, its superseded model and its dependencies before the call, as shown in the example.
In CGMES 2.4 node-breaker, the header also has the EquipmentOperation profile, as the full EQ export.
The export fails if the header has no superseded model.

`EquipmentExport.write` calculates the difference before it writes the header. If the export fails, it writes nothing.

### Supported changes of an EQ difference

A change is supported only if the EQ objects of the difference contain the changed value.
The following table gives the supported changes of each kind of identifiable:

| Identifiable                          | Supported changes                                       | CGMES objects                         |
|---------------------------------------|---------------------------------------------------------|---------------------------------------|
| Line                                  | `r`, `x`, `g1`, `b1`, `g2`, `b2`, limit values          | `ACLineSegment`, limit values         |
| Boundary line                         | `r`, `x`, `g`, `b`, limit values                        | `ACLineSegment`, limit values         |
| Two windings transformer              | `r`, `x`, `g`, `b`, limit values                        | `PowerTransformerEnd`, limit values   |
| Three windings transformer            | `r`, `x`, `g`, `b` of each leg, limit values            | `PowerTransformerEnd`, limit values   |
| Voltage level                         | Low and high voltage limits                             | `VoltageLevel`                        |

The limit values are the permanent limit and the values of the temporary limits of the current, active power and apparent power limits.
In CGMES 2.4, a limit value is in `value`. In CGMES 3, it is in `normalValue`.
CGMES 2.4 bus-branch has no `ActivePowerLimit` and no `ApparentPowerLimit`, as the full EQ export: a change of these limits is an unsupported change.

`EqExportedIdentifiables.capabilities()` gives the same supported changes as a map, as `SshExportedIdentifiables.capabilities()`.
A new limits object (for example `limits1_CURRENT`) is supported only if it has the same limits as the old one, with other values.

An EQ difference changes only the values of existing objects. The other changes are unsupported, for example:
- A change of the acceptable durations of the temporary limits: a new duration or a removed duration. The full EQ export puts the duration in the ids of the limit value and of its type. Thus the change adds or removes objects.
- The removal of limits, a change of the selected limits group, or a change of the name of a temporary limit.
- A change of other EQ data, for example the rated voltages of a transformer.

The EQ export skips the changes that an SSH difference supports. The SSH export skips the changes that an EQ difference supports. Neither export reports these changes as unsupported changes.
Thus you can give the same recorded events to `setSshDifferenceEvents` and to `setEqDifferenceEvents`, and export an SSH and an EQ difference of the same changes.

### Unsupported changes in an EQ difference

`UnsupportedChangeBehavior` tells what to do with the unsupported changes, as in an [SSH difference](#unsupported-changes-in-a-difference).

A difference cannot contain an identifiable in these cases:
- An old value that the identifiable needs is unknown, for example after a change of the selected limits group.
- The changes add or remove a CGMES object of the identifiable, for example a new acceptable duration of a temporary limit.
- The changes change the name of a limit value.

`FAIL` throws an exception. `IGNORE` leaves the identifiable out of the difference, with all its changes.

### EQ difference objects

`EquipmentExport.exportDifference` gives the difference as a `CgmesDifference`, without XML.
To write it as an EQ difference file, give it to `EquipmentWriter.writeDifference`, with the model of the header:

```java
CgmesDifference difference = EquipmentExport.exportDifference(network, context);
new EquipmentWriter(writer, context).writeDifference(network, model, difference);
```

The section [EQ difference model](import.md#eq-difference-model) of the import gives the update of a network with an EQ difference file.

## Topology kind

The elements written in the exported files depend on the topology kind of the export and on the CIM version.
By default, the export topology kind is computed from the IIDM network's `VoltageLevel` [connectivity level](../../grid_model/network_subnetwork.md#voltage-level) as follows:
* If all `VoltageLevel` of the network are at `node/breaker` connectivity level, then the export topology kind is `NODE_BREAKER`
* If all `VoltageLevel` of the network are at `bus/breaker` connectivity level, then the export topology kind is `BUS_BRANCH`
* If some `VoltageLevel` of the network are at `node/breaker` and some other at `bus/breaker` connectivity level, then the export's topology kind depends on the CIM version for export:
it is `BUS_BRANCH` for CIM 16 and `NODE_BREAKER` for CIM 100

It is however possible to ignore the computed export topology kind and force it to be `NODE_BREAKER` or `BUS_BRANCH` by setting the parameter [`iidm.export.cgmes.topology-kind`](#options).

The various configurations and the differences in what's written are summarized in the following table:

| CIM version | Export<br/>topology kind | Connectivity elements<br/>are written | CIM 16 Equipment Operation<br/>elements are written |
|-------------|--------------------------|---------------------------------------|-----------------------------------------------------|
| 16          | `NODE_BREAKER`           | Yes (*)                               | Yes                                                 |
| 16          | `BUS_BRANCH`             | No                                    | No                                                  |
| 100         | `NODE_BREAKER`           | Yes (*)                               | Yes                                                 |
| 100         | `BUS_BRANCH`             | Yes (**)                              | Yes                                                 |

### Connectivity elements
* Non-retained `Switch` are always written in the case of a `NODE_BREAKER` export, and never written in the case of a `BUS_BRANCH` export.
  * Having non-retained open switches in a node/breaker network that is exported as bus/branch may result in multiple connectivity components in the exported network.
  * To avoid this, it would be best to close all non-retained switches in the case before exporting it.
  * Then, the maximum amount of connectivity will be preserved in the export, and the bus/branch exported files can more easily be used for later calculations.
* `ConnectivityNode` are:
  * Never exported in the case of a CIM 16 `BUS_BRANCH` export
  * (*) Always exported in the case of a `NODE_BREAKER` export. If the VoltageLevel's connectivity level is `node/breaker`,
they are exported from nodes, and if the VoltageLevel's connectivity level is `bus/breaker`, they are exported from buses
  * (**) Exported from buses of the BusBreakerView in case of a CIM 100 `BUS_BRANCH` export

### CIM 16 Equipment Operation elements
If the version is CIM 16, a `BUS_BRANCH` export is intrinsically linked to not writing the _operation_ stereotype elements.

This means the following classes are not written:
* `ConnectivityNode`
* `StationSupply`
* `GroundDisconnector`
* `ActivePowerLimit`
* `ApparentPowerLimit`
* `LoadArea`
* `SubLoadArea`
* `SvStatus`

As well as the following attributes:
* `LoadGroup.SubLoadArea`
* `ControlArea.EnergyArea`

In CIM 100 these elements have been integrated in the core equipment profile and can be written even if the export is `BUS_BRANCH`.

## Conversion from PowSyBl grid model to CGMES

The following sections describe in detail how each supported PowSyBl network model object is converted to CGMES network components.

(cgmes-battery-export)=
### Battery

PowSyBl [`Battery`](../../grid_model/network_subnetwork.md#battery) is exported as `SynchronousMachine` with `HydroGeneratingUnit`.

<span style="color: red">TODO details</span>

(cgmes-busbar-section-export)=
### BusbarSection

PowSyBl [`BusbarSection`](../../grid_model/network_subnetwork.md#busbar-section) is exported as CGMES `BusbarSection`.

<span style="color: red">TODO details</span>

(cgmes-boundary-line-export)=
### BoundaryLine

PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line) is exported as several CGMES network objects.
Each boundary line will be exported as one `EquivalentInjection` and one `ACLineSegment`.

<span style="color: red">TODO details</span>

### Detailed DC model

#### DC node, DC bus

PowSyBl [`DcNode`](../../grid_model/network_subnetwork.md#dc-node) is exported as CGMES `DCNode` in case of a node breaker export. 
In case of a bus-branch export, PowSyBl `DcBus` is exported as CGMES `DCNode` if CIM version is 100 and CGMES `DCNode` is not created at all if CIM version is 16.
When a CGMES `DCNode` is created, it has the following attribute:
- EQ `DCEquipmentContainer` is a CGMES `DCConverterUnit`, which is the container of the closest converter. A PowSyBl `DcNode` 
that is equidistant from several converters (e.g. a node in the middle of an MTDC network, not directly connected to any
converter) is assigned the container of the converter with the lowest id.

PowSyBl `DcBus` is always exported as CGMES `DCTopologicalNode`, with the attribute:
- TP `DCEquipmentContainer` that references the same CGMES `DCConverterUnit`


#### DC Line

PowSyBl [`DcLine`](../../grid_model/network_subnetwork.md#dc-line) is exported as CGMES `DCLineSegment`, with attribute:
- EQ `resistance` is copied from `R`.

#### DC Switch

PowSyBl [`DcSwitch`](../../grid_model/network_subnetwork.md#dc-switch) is exported as:
- CGMES `DCBreaker` if attribute `Kind` is `BREAKER`.
- CGMES `DCDisconnector` if attribute `Kind` is `DISCONNECTOR`.

#### DC Ground

PowSyBl [`DcGround`](../../grid_model/network_subnetwork.md#dc-ground) is exported as CGMES `DCGround`, with attribute:
- EQ `r` is copied from `R`.

#### AC/DC Converter (Line Commutated Converter, Voltage Source Converter)
PowSyBl [`LineCommutatedConverter`](../../grid_model/network_subnetwork.md#line-commutated-converter) is exported as CGMES `CsConverter`,
and PowSyBl [`VoltageSourceConverter`](../../grid_model/network_subnetwork.md#voltage-source-converter) as CGMES `VsConverter`.
They share the following attributes:
- EQ `idleLoss` is copied from `IdleLoss`.
- EQ `switchingLoss` is copied from `SwitchingLoss`.
- EQ `resistiveLoss` is copied from `ResistiveLoss`.
- EQ `ratedUdc` is copied from the `NominalV` of the associated `DcNode`.
- EQ `PccTerminal` is copied from `PccTerminal`.
- SSH `targetPpcc` is copied from `TargetP`.
- SSH `targetUdc` is copied from `TargetVdc`.
- SSH `p` is the PCC terminal's `P` value.
- SSH `q` is the PCC terminal's `Q` value.

Specific `LineCommutatedConverter` attributes:
- SSH `pPccControl` is `CsPpccControlKind.activePower` if `ControlMode` is `P_PCC`, else it is `CsPpccControlKind.dcVoltage`.
- SSH `operatingMode` is `CsOperatingModeKind.rectifier` if the `TargetP` is greater than 0, else it is `CsOperatingModeKind.inverter`.
- SSH `targetAlpha` is defaulted to 0.
- SSH `targetGamma` is defaulted to 0.
- SSH `targetIdc` is defaulted to 0.

Specific `VoltageSourceConverter` attributes:
- SSH `pPccControl` is `VsPpccControlKind.pPcc` if `ControlMode` is `P_PCC`, else it is `VsPpccControlKind.udc`.
- SSH `qPccControl` is `VsQpccControlKind.voltagePcc` if `VoltageRegulatorOn` is set to `true`, else it is `VsQpccControlKind.reactivePcc`.
- SSH `targetUpcc` is copied from `VoltageSetpoint`.
- SSH `targetQpcc` is copied from `ReactivePowerSetpoint`.
- SSH `droop` is defaulted to 0.
- SSH `droopCompensation` is defaulted to 0.
- SSH `qShare` is defaulted to 0.

(cgmes-generator-export)=
### Generator

PowSyBl [`Generator`](../../grid_model/network_subnetwork.md#generator) is exported as CGMES `SynchronousMachine`.

#### Regulating control

If the network comes from a CIM-CGMES model and a generator initially has a `RegulatingControl`, it will still have one at export.
Otherwise, a `RegulatingControl` is always exported for generators, except if it has no regulating capabilities because
$minQ = maxQ$.

A `RegulatingControl` is exported with `RegulatingControl.mode` set to `RegulatingControlModeKind.reactivePower` when a
generator has the extension [`RemoteReactivePowerControl`](../../grid_model/extensions.md#remote-reactive-power-control)
with the `enabled` activated and the generator attribute `voltageRegulatorOn` set to `false`. In all other cases, a
`RegulatingControl` is exported with `RegulatingControl.mode` set to `RegulatingControlModeKind.voltage`.

#### SynchronousMachine type (EQ) and operatingMode (SSH)

The `SynchronousMachine.type` is exported in the EQ profile depending on the [reactive limits](../../grid_model/additional.md#reactive-limits) of the
generator or battery and its capacity to behave like a condenser (a battery can behave like a condenser but does not have the flag `isCondenser` so we consider it as `true`):
- if the flag `isCondenser` is `true`:
  - if the minimum and the maximum active power limit are positive, then the generator or battery will be exported as `generatorOrCondenser`,
  - if the minimum and the maximum active power limit are negative, then the generator or battery will be exported as `motorOrCondenser`,
  - if the minimum and the maximum active power limit are both equal to zero, then the generator or battery will be exported as `condenser`,
  - otherwise, the generator or battery will be exported as `generatorOrCondenserOrMotor`.
- if the flag `isCondenser` is `false`:
  - if the minimum active power limit is positive, then the generator or battery will be exported as `generator`,
  - if the maximum active power limit is negative, then the generator or battery will be exported as `motor`,
  - otherwise, the generator will be exported as `generatorOrMotor`.

The `SynchronousMachine.operatingMode` is exported in the SSH profile depending on the target active
power of the generator or battery and on fact that it is regulating or not:
- if the target active power is positive, then the generator or battery will be exported as `generator`,
- if the target active power is negative, then the generator or battery will be exported as `motor`,
- if the target active power is zero and the generator or battery is regulating, then the operating mode will be `condenser` if it is allowed by its `SynchronousMachine.type`.
- otherwise, the generator or battery will be exported as `generator` if is allowed by its `SynchronousMachine.type`,
otherwise `motor` and otherwise `condenser`.
To know if the generator or battery is behaving as a condenser, its `targetV`, `targetQ` and `voltageRegulatorOn` attributes are used.

(cgmes-hvdc-export)=
### HVDC line and HVDC converter stations

A PowSyBl [`HVDCLine`](../../grid_model/network_subnetwork.md#hvdc-line) and its two [`HVDCConverterStations`](../../grid_model/network_subnetwork.md#hvdc-converter-station)
represents a monopole with ground return configuration. As such, it is exported to CGMES EQ as a `DCLineSegment` with two `DCConverterUnits`, where each unit contains:
- A specialization of `ACDCConverter`, depending on the `HvdcConverterStation.HvdcType`:
  - A `CsConverter` if the type is `LCC`.
  - A `VsConverter` if the type is `VSC`.
- A `DCGround`

Both unit `operationMode` is `DCConverterOperatingModeKind.monopolarGroundReturn`.

Both converter `ratedUdc` is `NominalV` of the `HvdcLine`.

As for the CGMES SSH export:

The converter `pPccControl` is:
- Active power control kind at rectifier side:
  - `CsPpccControlKind.activePower` for `CsConverter`.
  - `VsPpccControlKind.pPcc` for `VsConverter`.
- DC voltage control kind at inverter side:
  - `CsPpccControlKind.dcVoltage` for `CsConverter`.
  - `VsPpccControlKind.udc` for `VsConverter`.

The corresponding targets are exported as follows:
- At rectifier side, `ACDCConverter.targetPpcc` is equal to `HvdcLine`'s `ActivePowerSetpoint`.
- At inverter  side, `ACDCConverter.targetUdc` is equal to $NominalV - U_{R}$, where $U_{R}$ is the voltage drop caused by the line's resistance
and is equal to: $U_{R} = R \times \frac{ActivePowerSetpoint}{NominalV}$

For VSC lines, the `qPccControl` is the same for both rectifier and inverter, and depends on the regulation mode:
- It is `VsQpccControlKind.voltagePcc` if VSC voltage regulation is on.
- It is `VsQpccControlKind.reactivePcc` if VSC voltage regulation is off.

The corresponding targets are:
- In case of voltage regulation, `targetUpcc` is set to `VscConverterStation.VoltageSetpoint`.
- In case of reactive power regulation, `targetQpcc` is set to `VscConverterStation.ReactivePowerSetpoint`.

(cgmes-line-export)=
### Line

PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line) is exported as `ACLineSegment`.
The attribute `ConductingEquipment.BaseVoltage` is written from the `nominalV` of the voltage level on both sides of the line:
- if the nominal voltage is the same on both sides of the `Line`, then the `BaseVoltage` is set to this nominal voltage,
- otherwise, it is set to the highest nominal voltage.

<span style="color: red">TODO details</span>

(cgmes-load-export)=
### Load

PowSyBl [`Load`](../../grid_model/network_subnetwork.md#load) is exported as `ConformLoad`, `NonConformLoad`, `EnergyConsumer`, `EnergySource`.

The CGMES class used for the export is determined as follows:
- If the `Load` has a [`LoadDetail`](../../grid_model/extensions.md#load-detail) extension:
  - it is exported as `ConformLoad` if the fixed part is zero and the variable part is non-zero,
  - it is exported as `NonConformLoad` if the variable part is zero and the fixed part is non-zero,
- If the `Load` has no [`LoadDetail`](../../grid_model/extensions.md#load-detail) extension, it is exported as `EnergyConsumer`.
- If the active power `P0` is negative, the load is exported as `EnergySource` regardless of the extension.

If the `Load` had a CGMES original class stored as a property (i.e., it comes from a CGMES import), it is preserved at export as long as it remains consistent with the sign of `P0` and the [`LoadDetail extension`](../../grid_model/extensions.md#load-detail). An IIDM `Load` can be created from the following CGMES classes: `AsynchronousMachine`, `EnergySource`, `EnergyConsumer`, `ConformLoad`, `NonConformLoad`, `StationSupply`.

In the EQ profile, the exported element references the `EquipmentContainer` of the voltage level and a `LoadGroup` (`ConformLoadGroup` or `NonConformLoadGroup` depending on the class). 
A single `LoadArea` and `SubLoadArea` are created for the whole network.

If the `Load` has a load model (see [load model](../../grid_model/network_subnetwork.md#load)), a `LoadResponseCharacteristic` is exported in EQ and referenced by the load:
- For an exponential load model, the `exponentModel` attribute is set to `true`, and `pVoltageExponent` and `qVoltageExponent` are set from the model's `np` and `nq`.
- For a ZIP load model, the `exponentModel` attribute is set to `false`, and the constant power, current, and impedance parts are set accordingly.

In the SSH profile:
- For `ConformLoad`, `NonConformLoad` and `EnergyConsumer`, the attributes `EnergyConsumer.p` and `EnergyConsumer.q` are written from the IIDM `P0` and `Q0`.
- For `EnergySource`, the attributes `EnergySource.activePower` and `EnergySource.reactivePower` are written from the IIDM `P0` and `Q0`.
- For `AsynchronousMachine`, the attributes `RotatingMachine.p` and `RotatingMachine.q` are written from the IIDM `P0` and `Q0`. 
  Additionally, the mandatory attributes `controlEnabled` and `asynchronousMachineKind` are also exported.
  `controlEnabled` is always set to `false`, while `asynchronousMachineKind` is determined by the active power.
  If it is greater than or equal to 0.0, the machine is considered a `motor`, otherwise, it is considered a `generator`.

NOTE: SSH attributes for active and reactive power of `EnergySource` and `AsynchronousMachine` in CGMES must be given with load sign convention, so no sign change has to be made from IIDM `P0, Q0` values.
In the SV profile, a `SvPowerFlow` is written for the terminal of the load with the terminal `P` and `Q` values.

(cgmes-fictitious-injections-export)=
### Fictitious injections (fictitiousP0/fictitiousQ0)

The fictitious injections on buses (bus-branch topology) or on nodes (node-breaker topology) are created using:
- Bus topology: `Bus.setFictitiousP0(double)` and `Bus.setFictitiousQ0(double)`
- Node-breaker: `VoltageLevel.getNodeBreakerView().setFictitiousP0(int node, double)` and `setFictitiousQ0(int node, double)`

These fictitious injections are exported in CGMES as either a `NonConformLoad` or an `EnergySource`, depending on the sign of `fictitiousP0`, 
with values written to SSH and connectivity/topology bindings set according to the network topology and CIM version. 
A corresponding 'SvPowerFlow' is written for the terminal in the SV.
In case of a node-breaker or CIM100 export, the terminal will refer to a `ConnectivityNode`.

If the EQ profile is not exported and the network contains fictitious injections, note that the references to equipment in the SSH and SV will be invalid.

(cgmes-shunt-compensator-export)=
### Shunt compensator

PowSyBl [`ShuntCompensator`](../../grid_model/network_subnetwork.md#shunt-compensator) is exported as `LinearShuntCompensator` or `NonlinearShuntCompensator` depending on their models.
The CGMES SSH `sections` is written from the IIDM `SectionCount`, and the CGMES SV `SvShuntCompensatorSections.sections`
is written from the IIDM `SolvedSectionCount` if present, otherwise `SectionCount`.

#### Regulating control

If the network comes from a CIM-CGMES model and a shunt compensator initially has a `RegulatingControl`, it will still
have one at export.

A shunt compensator with local voltage control (i.e., the regulating terminal is the same of the terminal of connection)
and no valid voltage target will not have any exported regulating control. In all other cases, a `RegulatingControl`
is exported with `RegulatingControl.mode` set to `RegulatingControlModeKind.voltage`.

(cgmes-static-var-compensator-export)=
### StaticVarCompensator

PowSyBl [`StaticVarCompensator`](../../grid_model/network_subnetwork.md#static-var-compensator) is exported as `StaticVarCompensator`.

#### Regulating control

If the network comes from a CIM-CGMES model and a static VAR compensator initially has a `RegulatingControl`, it will still
have one at export.

A static VAR compensator which voltage control is local (i.e., the regulating terminal is the same of the terminal of
connection) and no valid voltage or reactive power target will not have any exported regulating control.

A `RegulatingControl` is exported with `RegulatingControl.mode` set to `RegulatingControlModeKind.reactivePower` when
the static VAR compensator mode is `REACTIVE_POWER`. A `RegulatingControl` is exported with `RegulatingControl.mode` set
to `RegulatingControlModeKind.voltage` when the static VAR compensator mode is `VOLTAGE`. When the static VAR compensator
is `OFF`, the exported regulating control mode will be reactive power only if the voltage target is not valid but the
reactive power target is. Otherwise, the exported mode will be voltage.

(cgmes-substation-export)=
### Substation

PowSyBl [`Substation`](../../grid_model/network_subnetwork.md#substation) is exported as `Substation`.

<span style="color: red">TODO details</span>

(cgmes-switch-export)=
### Switch

PowSyBl [`Switch`](../../grid_model/network_subnetwork.md#breakerswitch) is exported as CGMES `Breaker`, `Disconnector` or `LoadBreakSwitch` depending on its `SwitchKind`.

<span style="color: red">TODO details</span>

(cgmes-three-winding-transformer-export)=
### ThreeWindingsTransformer

PowSyBl [`ThreeWindingsTransformer`](../../grid_model/network_subnetwork.md#three-winding-transformer) is exported as `PowerTransformer` with three `PowerTransformerEnds`.
If the transformer has a `TapChanger`, the CGMES SSH `step` is written from the IIDM `TapPosition` and the CGMES SV
`SVtapStep` is written from the IIDM `SolvedTapPosition` if it is not null, otherwise `TapPosition`.

#### Tap changer control

If the network comes from a CIM-CGMES model and the tap changer has initially a `TapChangerControl`, it always has at export
too. Otherwise, a `TapChangerControl` is exported for the tap changer if it is considered as defined. A `RatioTapChanger`
is considered as defined if it has a valid regulation value, a valid target deadband and a non-null regulating terminal.
A `PhaseTapChanger` is considered as defined if it has a valid regulation value, a valid target deadband, and a non-null regulating terminal.

In a `RatioTapChanger`, the `TapChangerControl` is exported with `RegulatingControl.mode` set to `RegulatingControlModeKind.reactivePower` when
`RatioTapChanger` `regulationMode` is set to `REACTIVE_POWER`, and with `RegulatingControl.mode` set to `RegulatingControlModeKind.voltage` when
`RatioTapChanger` `regulationMode` is set to `VOLTAGE`.

In a `PhaseTapChanger`, the `TapChangerControl` is always exported with `RegulatingControl.mode` set to `RegulatingControlModeKind.activePower`.
If the original `PhaseTapChanger` `regulationMode` is `CURRENT_LIMITER`, the `TapChangerControl` regulation is disabled,
the regulation target value and deadband are set to 0, and an `OperationalLimitSet` with a `CurrentLimit` is created
at the regulated terminal with the regulation value.

(cgmes-two-winding-transformer-export)=
### TwoWindingsTransformer

PowSyBl [`TwoWindingsTransformer`](../../grid_model/network_subnetwork.md#two-winding-transformer) is exported as `PowerTransformer` with two `PowerTransformerEnds`.

If the IIDM `TwoWindingsTransformer` does not have a `ratedS`, then a default value of `100` is exported for `PowerTransformerEnd.ratedS` as this field is mandatory.
The `ratedS` will be the same on both ends of the `PowerTransformer`.

If the transformer has a `TapChanger`, the CGMES SSH `step` is written from the IIDM `TapPosition` and the CGMES SV
`SVtapStep` is written from the IIDM `SolvedTapPosition` if it is not null, otherwise `TapPosition`.

Tap changer controls for two-winding transformers are exported following the same rules explained in the previous section about three-winding transformers. See [tap changer control](#tap-changer-control).

(cgmes-operational-limits-export)=
### Operational limits

PowSyBl exports IIDM loading limits to CGMES OperationalLimit elements as follows:
- Permanent limits are exported with type PATL (Permanent Allowable Transmission Limit) and a corresponding OperationalLimit value.
- Temporary limits are exported with type TATL (Temporary Allowable Transmission Limit), parameterized by the acceptable duration in seconds.
If a temporary limit name is empty in IIDM, a fallback name is written in EQ as: TATL <acceptableDurationInSeconds> (for example: TATL 600).

This applies to CurrentLimits, ActivePowerLimits, and ApparentPowerLimits.


(cgmes-voltage-level-export)=
### Voltage level

PowSyBl [`VoltageLevel`](../../grid_model/network_subnetwork.md#voltage-level) is exported as `VoltageLevel`.

<span style="color: red">TODO details</span>

## Extensions

(cgmes-control-areas-export)=
### Control areas

PowSyBl [`ControlAreas`](import.md#control-areas) are exported as several `ControlArea`.

<span style="color: red">TODO details</span>

(cgmes-export-options)=
## Options

These properties can be defined in the configuration file in the [import-export-parameters-default-value](../../user/configuration/import-export-parameters-default-value.md#import-export-parameters-default-value) module.

Note that if you are exporting a network that does not come from CGMES, you can use the [`iidm.import.cgmes.boundary-location`](#options) property to define the location of the boundary files to use as reference.

**iidm.export.cgmes.base-name**<br>
Optional property that defines the base name of the exported files. Exported CGMES files' names will look like this:
```
<base_name>_EQ.xml
<base_name>_TP.xml
<base_name>_SSH.xml
<base_name>_SV.xml
```
By default, the base name is the network's name if it exists, or else the network's ID.

**iidm.export.cgmes.boundary-eq-id**<br>
Optional property that defines the ID of the EQ-BD model if there is any.
Its default value is `null`: we consider there is no EQ-BD model to consider.
If this property is defined, then this ID will be written in the header of the exported EQ file.

**iidm.export.cgmes.boundary-tp-id**<br>
Optional property that defines the ID of the TP-BD model if there is any.
Its default value is `null`: we consider there is no TP-BD model to consider.
If this property is defined, then this ID will be written in the header of the exported SV file.

**iidm.export.cgmes.cim-version**<br>
Optional property that defines the CIM version number in which the user wants the CGMES files to be exported.
CIM versions 16 and 100 are supported i.e. its valid values are `16` and `100`.
If not defined, and the network has the extension `CimCharacteristics`, the CIM version will be the one indicated in the extension. If not, its default value is `16`.
CIM version 16 corresponds to CGMES 2.4.15.
CIM version 100 corresponds to CGMES 3.0.

**iidm.export.cgmes.encode-ids**<br>
Optional property that must be used if IIDM IDs that are not compliant with CGMES requirements are to be used as CGMES IDs. `true` by default. Used for debugging purposes.

**iidm.export.cgmes.export-boundary-power-flows**<br>
Optional property that defines if power flows at boundary nodes are to be exported in the SV file or not. `true` by default.

**iidm.export.cgmes.export-power-flows-for-switches**<br>
Optional property that defines if power flows of switches are exported in the SV file. `true` by default.

**iidm.export.cgmes.naming-strategy**<br>
Optional property that defines which naming strategy is used to transform IIDM identifiers to CGMES identifiers.
Available naming strategies are:
- `identity`: For IIDM objects that have an ID (e.g. TwoWindingTransformer), the CGMES ID is identical to the IIDM ID.
For IIDM objects that don't have an ID (e.g. TapChanger), either the CGMES ID is contained in a property or an alias
(this is typically the case when the network is the result of a CGMES import) and is exported as such, 
or there is no such property or alias and a combination of IIDM properties and constants is used to generate the CGMES ID.
- `cgmes`: The ID that would be generated by the identity naming strategy serves as basis.
When that ID is CGMES compliant (against IEC 61970-552), it is exported as such.
Otherwise, that ID is used to generate a compliant CGMES one in a deterministic way.

Its default value is `identity`.
You can also define a custom naming strategy by implementing the `NamingStrategy` interface on your own project and declare
a `NamingStrategyProvider` that can be automatically discovered. Then in this parameter, you can specify the name of the provider.

**iidm.export.cgmes.uuid-namespace**<br>
Optional property related to the naming strategy specified in `iidm.export.cgmes.naming-strategy`. When new CGMES IDs have to be generated, a mechanism that ensures creation of new, stable identifiers based on IIDM IDs is used (see [RFC 4122](https://datatracker.ietf.org/doc/html/rfc4122)). These new IDs are guaranteed to be unique inside a namespace given by this UUID. By default, it is the name-based UUID fo the text "powsybl.org" in the empty namespace.

**iidm.export.cgmes.profiles**<br>
Optional property that determines which instance files will be exported.
By default, it is a full CGMES export: the instance files for the profiles EQ, TP, SSH and SV are exported.

**iidm.export.cgmes.topology-kind**<br>
Optional property that defines the topology kind of the export. Allowed values are: `NODE_BREAKER` and `BUS_BRANCH`.
By default, the export topology kind reflects the network's voltage levels connectivity level detail: node/breaker or bus/breaker.
This property is used to bypass the natural export topology kind and force a desired one (e.g. export as bus/branch a node/breaker network).

**iidm.export.cgmes.modeling-authority-set**<br>
Optional property allowing to write a custom modeling authority set in the exported file headers. `powsybl.org` by default.
If a Boundary set is given with the property `iidm.import.cgmes.boundary-location` and the network sourcing actor is found inside it, then the modeling authority set will be obtained from the boundary file without the need to set this property.
The sourcing actor can be specified using the parameter `iidm.export.cgmes.sourcing-actor`.

**iidm.export.cgmes.model-description**<br>
Optional property allowing to write a custom model description in the file headers.
By default, the model description is `EQ model` for the EQ file, `TP model` for the TP file, `SSH model` for the SSH
file and `SV model` for the SV file.

**iidm.export.cgmes.export-transformers-with-highest-voltage-at-end1**<br>
Optional property defining whether the transformers should be exported with the highest voltage at end 1, even if it might not be the case in the IIDM model.
This property is set to `false` by default.

**iidm.export.cgmes.export-load-flow-status**<br>
Optional property that indicates whether the load flow status (`converged` or `diverged`) should be
written for the `TopologicalIslands` in the SV file. If `true`, the status will be computed by checking, for every bus,
if the voltage and angle are valid, and if the bus is respecting Kirchhoff's first law. For the latter, we check that
the sums of active power and reactive power at the bus are higher than a threshold defined by the properties
`iidm.export.cgmes.max-p-mismatch-converged` and `iidm.export.cgmes.max-q-mismatch-converged`.
This property is set to `true` by default.

**iidm.export.cgmes.export-all-limits-group**<br>
Optional property that defines whether all OperationalLimitsGroup should be exported, or only the selected (active) ones.
This property is set to `true` by default, which means all groups are exported (not only the active ones).

**iidm.export.cgmes.export-generators-in-local-regulation-mode**<br>
Optional property that allows to export voltage regulating generators in local regulation mode. This doesn't concern reactive power regulating generators.
If set to true, the generator's regulating terminal is set to the generator's own terminal and the target voltage is rescaled accordingly.
This property is set to `false` by default.

**iidm.export.cgmes.max-p-mismatch-converged**<br>
Optional property that defines the threshold below which a bus is considered to be balanced for the load flow status of the `TopologicalIsland` in active power. If the sum of all the active power of the terminals connected to the bus is greater than this threshold, then the load flow is considered to be divergent. Its default value is `0.1`, and it should be used only if the `iidm.export.cgmes.export-load-flow-status` property is set to `true`.

**iidm.export.cgmes.max-q-mismatch-converged**<br>
Optional property that defines the threshold below which a bus is considered to be balanced for the load flow status of the `TopologicalIsland` in reactive power. If the sum of all the reactive power of the terminals connected to the bus is greater than this threshold, then the load flow is considered to be divergent. Its default value is `0.1`, and it should be used only if the `iidm.export.cgmes.export-load-flow-status` property is set to `true`.

**iidm.export.cgmes.export-sv-injections-for-slacks**<br>
Optional property to specify if the total mismatch left after power flow calculation at IIDM slack buses should be exported as an SvInjection.
This property is set to `true` by default.

**iidm.export.cgmes.sourcing-actor**<br>
Optional property allowing to specify a custom sourcing actor. If a Boundary set with reference data is provided for the export through the parameter `iidm.import.cgmes.boundary-location`, the value of this property will be used to look for the modeling authority set and the geographical region to be used in the export.
No default value is given.
If this property is not given, the export process will still try to determine the sourcing actor from the IIDM network if it only contains one country.

**iidm.export.cgmes.model-version**<br>
Optional property defining the version of the exported CGMES file. It will be used if the version is not already available in the network.
The version will be written in the header of each exported file and will also be used to generate a unique UUID for the `FullModel` field.
Its default value is 1.

**iidm.export.cgmes.business-process**<br/>
The business process in which the export takes place. This is used to generate unique UUIDs for the EQ, TP, SSH and SV file `FullModel`.
Its default value is `1D`.

**iidm.export.cgmes.cgm_export**<br>
Optional property to specify the export use-case: IGM (Individual Grid Model) or CGM (Common Grid Model).
To export instance files of a CGM, set the value to `True`. The default value is `False` to export network as an IGM.

**iidm.export.cgmes.cgm-export-with-tp**<br>
Optional property that defines whether the TP (Topology) profile should be exported during a CGM quick export (see **iidm.export.cgmes.cgm_export**).
This property is only taken into account during a CGM quick export. By default, no TP file is written during the CGM export.
It can be set to `CGM` to export a single TP file for the CGM, or `IGM` to export a TP file for each IGM.
An empty or invalid string will be considered as no TP file will be exported.


**iidm.export.cgmes.update-dependencies**<br>
Optional property to determine if dependencies in the exported instance files should be managed automatically. The default value is `True`.
