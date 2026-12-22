# Import

The CIM-CGMES importer reads and converts a CIM-CGMES model to the PowSyBl grid model. The import process is performed in two steps:
- Read input files into a triplestore
- Convert CIM-CGMES data retrieved by SPARQL requests from the created triplestore to PowSyBl grid model

The data in input CIM/XML files uses RDF (Resource Description Framework) syntax. In RDF, data is described making statements about resources using triplet expressions: (subject, predicate, object).

The CIM-CGMES importer supports reading CIM/XML profile files from one of the following data sources:
- a folder containing all uncompressed profile files
- a folder containing the zipped profile files, each one being in a separate zip file
- a zipped file containing all profile files

To describe the conversion from CGMES to PowSyBl, we first introduce several ways of using the importer. We then present some generic considerations about the level of detail of the model (node/breaker or bus/branch), the identity of the equipments and equipment containment in substations and voltage levels. After that, the conversion for every CGMES relevant class is explained. Consistency checks and validations performed during the conversion are mentioned in the corresponding sections.

(cgmes-import-update)=
## Import / Update

In CGMES, the power system model is described using data organized into different profiles. 
This structure allows the equipment in the network and its physical characteristics to be defined in one profile (EQ), while operational data is provided in other profiles (SSH, TP and SV). 
As a result, it is common to have a single EQ file and multiple SSH files, for example, one for each of the 24 hours of the day.

To handle these cases properly, the importer supports subsequent updates to the initially imported model. 
You can use the `Network.read` method to perform the initial import, and then apply further updates with `network.update`, where network refers to the originally imported model.
The update reads the CGMES identifiers as the import does, using the parameters `iidm.import.cgmes.source-for-iidm-id` and `iidm.import.cgmes.decode-escaped-identifiers`, and loads the files in the triplestore given by `iidm.import.cgmes.powsybl-triplestore`; these parameters must have the same values as for the import.
Next, we present four use cases to illustrate how both methods can be applied:

**Import the entire model in a single step** 
You need to use the `Network.read` method, providing all the CGMES profiles.

**Import the complete model in two steps**
In the first step, only the EQ profile is imported using the `Network.read` method. 
Then, the operational data is imported using the `network.update` method, providing all or part of the following profiles: SSH, TP, and SV. 
The `network.update` method cannot be used with EQ profiles.

**Import one EQ file and 24 partial SSH files**
In this case, the 00 SSH file is the only complete file and contains data for all equipment. 
The remaining SSH files are partial, including only the changes relative to the preceding SSH file.
In the first step, we can import the EQ and 00 SSH files using the `Network.read` method. 
Then, we can perform one update for each of the remaining SSH files using the `network.update` method. 
Before performing the updates, the property `iidm.import.cgmes.use-previous-values-during-update` must be set to `true` to fill in any missing data in the partial SSH files using the values previously recorded in the model.
To update only the equipment of each partial SSH file, also set the property `iidm.import.cgmes.update-only-objects-in-files` to `true`. The equipment without data in the file then keeps its values and its flows.

PowSyBl uses variants to record operational data. In this case, we are performing the update on the same variant, so at the end, PowSyBl will only contain the operational data corresponding to the last hour.

**Import one EQ file and 24 SSH files, using a different variant for each SSH file**
In this case, all the SSH files contain data for all the equipment, but we want to record each SSH file on a different variant.
To do that, we first import the EQ and 00 SSH files using the `Network.read` method, recording the data in the default initial variant. 
Then, we perform an update for each of the remaining SSH files using the `network.update` method. 
However, before each update, we must create a new variant by cloning the initial one and set it as the working variant.
At the end, PowSyBl will contain the operational data for all 24 hours, with each hour recorded in a different variant.

**Update with a difference model**
If the data source contains a difference model file (`dm:DifferenceModel`), `network.update` imports the difference with `CgmesDifferenceImport`: it reads the file, checks it against the network, and applies it.

- The data source must contain only difference model files: one EQ, one SSH, or one EQ and one SSH. The update plans both, then applies the EQ difference first. The SSH difference must depend on the EQ difference or on the EQ model of the network. If one apply fails, the network does not change. The update refuses a data source with a difference model file and other CGMES files, and a difference model in a zip file inside the data source.
- A chain of differences is a sequence of updates. Each difference must supersede the SSH or EQ model of the network after the previous update, as its profile tells.
- The property `iidm.import.cgmes.difference-conflict-behavior` tells what to do with a conflict or with an unsupported change. The other import parameters do not apply to a difference model.

The section [Difference model update](#cgmes-difference-model-update) gives the details.

(cgmes-difference-model-update)=
## Difference model update

An SSH difference model file (`dm:DifferenceModel`) contains the changes of the SSH data of a network.
For each changed CGMES object, it gives the values before the changes (the reverse differences) and after the changes (the forward differences).
The [SSH difference export](export.md#ssh-difference-export) writes this file.
An EQ difference model file contains the changes of some EQ values. The section [EQ difference model](#cgmes-eq-difference-model-update) gives its rules.

### Stages of the import

The import of a difference has three stages. Each stage has a public method:
- Read: `CgmesDifferenceXmlReader.read` reads the file and gives a `CgmesDifferenceModel`: the header, the dates, and the reverse and the forward statements.
- Plan: `CgmesDifferenceImport.plan` checks the difference against the network, and gives a `CgmesDifferencePlan`. The plan does not change the network.
- Apply: `CgmesDifferenceImport.apply` writes the changes of the plan to the network.

`network.update` with a difference model file runs the three stages.
You can also run them from your code, for example to look at the plan before you apply it:

```java
CgmesDifferenceModel difference;
try (InputStream is = Files.newInputStream(Path.of("difference_SSH.xml"))) {
    difference = CgmesDifferenceXmlReader.read(is);
}
CgmesDifferencePlan plan = CgmesDifferenceImport.plan(network, difference, UnsupportedChangeBehavior.FAIL);
CgmesDifferenceImport.apply(network, plan, ReportNode.NO_OP);
```

The plan contains one `CgmesObjectChange` for each changed CGMES object: the current object of the network and the target object.
The current object is the object of the [partial SSH export](export.md#partial-ssh-export) of the network now.
The target object is the current object with the forward values of the properties that the update reads.

### Supported content

The import supports the content that the SSH difference export writes:
- The profile of the header is the SSH profile of the CIM version of the network.
- Each subject is a CGMES object of the partial SSH export of the network. The difference can give the subject with or without the first "_" of its `rdf:ID`.
- Each property is a property of this object, with one value on each side.
- Each property in the reverse differences is also in the forward differences.
- The difference can give all the properties of an object, or only the changed properties. Both give the same plan.

The section [Supported changes](export.md#supported-changes) of the export gives the IIDM changes that a difference can contain.

The import does not support the other content, for example:
- An added object (with its class only in the forward differences) or a removed object (with its class only in the reverse differences).
- A subject that the network does not know, or a subject without an object in the partial SSH export.
- A subject with another class than its object in the partial SSH export.
- A subject that the difference gives in more than one form, for example with and without the first "_".
- A property that the object does not have, or a property with more than one value.
- A property in the reverse differences without a value in the forward differences.
- A reference (`rdf:resource`) as the value of a property that the export writes as a literal.
- A header without a profile, or with another profile than the SSH profile of the network, for example the SSH profile of another CIM version.

The reader refuses a file with a class or a property outside the CIM namespace, for example in the `eu:` namespace.

### Properties that the update does not read

The SSH export also writes properties that the SSH update of the CGMES import does not use, because the network has no attribute for them.
The plan ignores the difference values of these properties, as the update does:
- The target object keeps the value of the export.
- A reverse value that is not the value of the export is not a conflict.

The plan finds the converter properties from the queries of the SSH update. A rule of the plan adds the two properties of the regulating control. The properties are:
- `CsConverter.targetAlpha`, `CsConverter.targetGamma` and `CsConverter.targetIdc`.
- `VsConverter.droop`, `VsConverter.droopCompensation` and `VsConverter.qShare`.
- `RegulatingControl.discrete`: the update uses it only to find the regulating control.
- `RegulatingControl.targetDeadband` of a regulating control that is not discrete, for example the control of a generator or of a static var compensator. Only the shunt compensators and the tap changers use a target deadband.

Thus the values of these properties in a difference from another tool are lost, with no error.

### Checks of the header

A difference applies only on the SSH model that it supersedes. The plan and the apply check the header:
- The header must have an id.
- The network must have an SSH model in its `CgmesMetadataModels` extension.
- The header must give its superseded models (`md:Model.Supersedes`), and they must contain the id of this SSH model.
- The id of the difference must not be the id of this SSH model.

A failure of these checks always throws an exception, also with `IGNORE`.
Thus the same difference does not apply two times.

### Conflicts and unsupported content

The plan compares each reverse value with the current value of the network, for each property that the update reads (see [Properties that the update does not read](#properties-that-the-update-does-not-read)).
If they are not equal, the change is a conflict. Two decimal numbers with the same value are equal, for example `600` and `600.0`, or `-0` and `0`.
The comparison has no tolerance: `1e-12` is not equal to `0`. A forward value without a reverse value is also a conflict.
A conflict shows that the network is not in the state of the sender before the changes.

`UnsupportedChangeBehavior` tells what to do with a conflict or with unsupported content:
- `FAIL`: throw an exception at the first one. The network does not change.
- `IGNORE`: log a warning for each one. For a conflict, the plan keeps the forward values, and the apply writes them over the current values of the network. For unsupported content, the plan leaves out the subject and keeps the other subjects.
  For a header without the SSH profile, the plan logs one warning and checks all the subjects.

`network.update` takes this value from the parameter [`iidm.import.cgmes.difference-conflict-behavior`](#cgmes-import-options).
`UnsupportedChangeBehavior` applies only to the plan. A refusal of the data source or of the reader, and a failure of the apply, always throw an exception.

### Apply of a plan

The apply writes the target objects of the plan as a partial SSH file in memory.
Then the SSH update of the CGMES import reads this file with `iidm.import.cgmes.update-only-objects-in-files` and `iidm.import.cgmes.use-previous-values-during-update` set to `true`, and with the other import parameters of the user.
Thus the update changes only the elements of the target objects, and the elements without a target object keep their SSH values.
An element can have several CGMES objects, for example a transformer with its tap changer and the regulating control of the tap changer. The CGMES objects of an element that are not in the plan keep their previous values.
The partial SSH file has no SV data. Thus, after the apply, the state variables of the network are:
- Flows: the elements of the target objects have no flows at their terminals (`NaN`), no solved tap position and no solved section count. The other elements keep their flows, their solved tap positions and their solved section counts.
- Voltages and angles: the update sets them again for all the buses. Without SV data, all the buses have no voltage and no angle (`NaN`).

The apply records the events of the update. The apply fails if the SSH update throws an exception.
The SSH update ignores some values with no exception:
- In the simplified DC model, the update gives the values of the converters and of their DC terminals from the HVDC line. A value of one converter that does not agree with the line is lost.
- In a node-breaker network, the switches give the connection status. The update ignores the `ACDCTerminal.connected` of the terminal of a switch or of a busbar section.
- IIDM has one regulating flag for `RegulatingControl.enabled` and `TapChanger.controlEnabled`. When the network does not regulate and the difference sets only one of the two flags to true, the update cannot know the other flag, and the regulation stays off.
- The update rounds `TapChanger.step` and `ShuntCompensator.sections` to the nearest integer. CGMES allows continuous values, but IIDM keeps only integer positions.

The apply does not check these values.

If the apply fails, it sets back the old value of each event with the IIDM setters.
It also sets back the case date, the forecast distance, the CGMES metadata and the voltages of the buses.
Then it throws an exception, and the network is as before the apply.
The listeners of the network get the events of the update, then the events of the undo.
If the undo fails, the exception contains the failure of the undo as a suppressed exception.

### Network after the apply

The apply changes the CGMES metadata and the dates of the network:
- The SSH model of the `CgmesMetadataModels` extension takes the id, the version, the description and the superseded models of the difference. Its profiles, its dependencies and its modeling authority set do not change. The other models do not change.
- The case date of the network is the scenario time of the difference, in UTC and to the second.
- The forecast distance of the network is the time from the creation of the difference to its scenario time.
- If the difference gives no dates, the network keeps its forecast distance and its case date, to the second.

A plan without changes gives the network the SSH model of the difference.

The listeners of the network get the events of the update of the network.
These events include the removal of the `CgmesMetadataModels` extension, because the update replaces it.
The partial SSH export does not support this event. To export the changes of an apply again as a difference, use `UnsupportedChangeBehavior.IGNORE`.

### Chain of differences

After the apply, the SSH model of the network has the id of the difference. Thus the next difference must supersede this id.
A difference that supersedes an older SSH model fails.

### Route for unsupported content

For a difference that the import does not support, for example a difference that adds or removes objects, use another route:
1. Apply the difference to the CGMES files of the model with an RDF tool outside PowSyBl.
2. Import the new CGMES files with `Network.read`.

This route imports the complete model again.

### Limits

`CgmesDifferenceImport.apply(Network, CgmesDifferencePlan, ReportNode)` runs the SSH update with the default values of the import parameters, except `iidm.import.cgmes.update-only-objects-in-files` and `iidm.import.cgmes.use-previous-values-during-update`.
Thus this method does not cover a network that the CGMES import read with other identifier parameters.
An example is `iidm.import.cgmes.source-for-iidm-id` set to `rdfID`.
For such a network, use `network.update` with the import parameters of the network: it gives them to `CgmesDifferenceImport.apply(Network, CgmesDifferencePlan, Properties, ReportNode)`.

(cgmes-eq-difference-model-update)=
### EQ difference model

An EQ difference model file contains the changes of some EQ values of a network: impedances, values of operational limits and voltage limits.
The [EQ difference export](export.md#eq-difference-export) writes this file.
A difference model with the EQ profile of the CIM version of the network is an EQ difference.
The import has the same three stages as for an SSH difference, with the same methods.
This section gives the rules that are different for an EQ difference.

#### Supported content

The import supports the content that the EQ difference export writes:
- The profiles of the header are the EQ profile and the EquipmentOperation profile of the CIM version of the network. The EquipmentOperation profile is optional.
- Each subject is a CGMES object that the EQ difference export writes for the network: an `ACLineSegment`, a `PowerTransformerEnd`, a `VoltageLevel`, or a limit value (`CurrentLimit`, `ActivePowerLimit` or `ApparentPowerLimit`).
- Each property is a property that the EQ difference export writes for this object.
  `ACLineSegment.gch` can be absent: the export writes it only if it is not zero. A voltage limit of a `VoltageLevel` can be absent: the export writes it only if it is defined.

The section [Supported changes](export.md#supported-changes-of-an-eq-difference) of the export gives the IIDM changes that an EQ difference can contain.

An EQ difference changes only the values of existing objects. The import does not support the other content, for example:
- An added or a removed object, for example a new acceptable duration of a temporary limit.
- A change of the name of a limit value.
- A property that the EQ difference export does not write, for example `Conductor.length` of an `ACLineSegment`.

The plan compares the reverse values with the current values of the network, as for an SSH difference.
An EQ difference has no property that the plan ignores: the plan compares all the properties.
[Conflicts and unsupported content](#conflicts-and-unsupported-content) gives what `FAIL` and `IGNORE` do.

#### Checks of the header

The checks of the header are the [checks of an SSH difference](#checks-of-the-header), with the EQ model instead of the SSH model:
the network must have an EQ model in its `CgmesMetadataModels` extension, the difference must supersede it, and the id of the difference must be new.

#### Apply of an EQ difference

The apply does not use the CGMES update. It sets the changed values with the IIDM setters, only on the identifiables of the plan:
- Line: `r` and `x`. `gch` and `bch` are the values of the complete line: the apply sets half of each value on each side, as the CGMES import. An absent `gch` is zero.
- Boundary line: `r`, `x`, `g` and `b`.
- Two windings transformer and leg of a three windings transformer: `r`, `x`, `g` and `b`. The apply converts the values of the `PowerTransformerEnd` objects to IIDM values. It uses the inverse of the conversion of the EQ export.
- Limit value: the permanent limit or the value of the temporary limit with the same acceptable duration, in the same operational limits group. If the group has the CGMES import property of this limit value, the apply sets it to the new value.
- Voltage level: the low and the high voltage limits. In a network imported from CGMES, the apply also sets the CGMES import properties of the voltage limits to the new values.

The apply sets only the changed values. For example, if only `r` of a line changes, the conductances and the susceptances of the two sides do not change.
The EQ values do not depend on the variant: the apply changes them in all the variants.
The apply does not change the state variables: the flows, the voltages and the angles keep their values.

The apply checks all the changes before it changes the network.
If a change contains a value that the apply cannot set, the apply fails, and the network does not change.
If a setter fails, the apply sets back the old values, as for an SSH difference (see [Apply of a plan](#apply-of-a-plan)).
It also sets back the CGMES import properties of the operational limits groups, because a change of these properties sends no event.

After the apply, the EQ model of the `CgmesMetadataModels` extension takes the id, the version, the description and the superseded models of the difference.
Its profiles, its dependencies and its modeling authority set do not change.
The models that depend on the old EQ model depend on the new EQ model.
The dates of the network do not change.
Thus the next EQ difference must supersede the id of this EQ difference.

#### EQ and SSH difference models in one update

`network.update` can apply an EQ and an SSH difference model of one data source.
The SSH difference obeys the rules of an SSH difference.
In particular, the plan ignores the values of the [properties that the update does not read](#properties-that-the-update-does-not-read).


(cgmes-import-level-of-detail)=
## Levels of detail: node/breaker and bus/branch

CGMES models defined at node/breaker level of detail will be mapped to PowSyBl node/breaker topology level. CGMES models defined at bus/branch level will be mapped to PowSyBl bus/breaker topology level.

For each equipment in the PowSyBl grid model, it is necessary to specify how it should be connected to the network.

If the model is specified at the bus/breaker level, a `Bus` must be specified for the equipment.

If the voltage level is built at node/breaker level, a `Node` must be specified when adding the equipment to PowSyBl. The conversion will create a different `Node` in PowSyBl for each equipment connection.

Using the `Node` or `Bus` information, PowSyBl creates a `Terminal` that will be used to manage the point of connection of the equipment to the network.

Some equipment, like switches, lines or transformers, have more than one point of connection to the Network.

In PowSyBl, a `Node` can have zero or one terminal. In CGMES, the `ConnectivityNode` objects may have more than one associated terminal. To be able to represent this in PowSyBl, the conversion process will automatically create internal connections between the PowSyBl nodes that represent equipment connections and the nodes created to map `ConnectivityNode` objects.

(cgmes-id-import)=
## Identity of model equipments

Almost all the equipments of the PowSyBl grid model require a unique identifier `Id` and may optionally have a human-readable `Name`. Whenever possible, these attributes will be directly copied from original CGMES attributes.

Terminals are used by CGMES and PowSyBl to define the points of connection of the equipment to the network. CGMES terminals have unique identifiers. PowSyBl does not allow terminals to have an associated identifier. Information about original CGMES terminal identifiers is stored in each PowSyBl object using aliases.

(cgmes-substation-voltage-level-import)=
## Equipment containers: substations and voltage levels

The PowSyBl grid model establishes the substation as a required container of voltage levels and transformers (two- and three-winding transformers and phase shifters). Voltage levels are the required container of the rest of the network equipment, except for the AC and DC transmission lines that establish connections between substations and are directly associated with the network model. All buses at the transformer ends should be kept in the same substation.

The CGMES model does not guarantee these hierarchical constraints, so the first step in the conversion process is to identify all the transformers with ends in different substations and all the breakers and switches with ends in different voltage levels. All the voltage levels connected by breakers or switches should be mapped to a single voltage level in the PowSyBl grid model. The first CGMES voltage level, in alphabetical order, will be the representative voltage level associated with the PowSyBl voltage level. The same criterion is used for substations, and the first CGMES substation will be the representative substation associated with the PowSyBl one. The joined voltage level and substation information is used in almost every step of the mapping between CGMES and PowSyBl models, and it is recorded in the `Context` conversion class, which keeps the data throughout the entire conversion process.

## Conversion from CGMES to PowSyBl grid model

The following sections describe in detail how each supported CGMES network object is converted to PowSyBl network model objects.

(cgmes-subnetwork-import)=

### Subnetwork

When importing a Common Grid Model (CGM) made of several Individual Grid Models (IGMs) merged together, by default each
IGM is imported into its own PowSyBl [`Subnetwork`](../../grid_model/network_subnetwork.md), and all the subnetworks are
then merged into a single PowSyBl `Network`. This behavior is controlled by the `iidm.import.cgmes.cgm-with-subnetworks`
import option, which defaults to `true`. Setting it to `false` disables this separation, so the CGM is imported directly
as a single flat `Network`.

When subnetwork separation is enabled, the `iidm.import.cgmes.cgm-with-subnetworks-defined-by` import option controls
how the importer groups CGMES files by IGM, and therefore how it builds each subnetwork:

- `MODELING_AUTHORITY` (the default): files are grouped by the modeling authority declared in the `FullModel` header of
  each CGMES instance file.
- `FILENAME`: files are grouped by the `sourcingActor` segment of the CGMES file naming convention (
  `<effectiveDateTime>_<businessProcess>_<sourcingActor>_<modelPart>_<fileVersion>`).

Subnetworks are imported in a deterministic order, sorted by their grouping key (modeling authority name or sourcing
actor name). As a result, the subnetworks of the imported `Network`, and the corresponding entries in the import report,
are always listed in the same, reproducible order.

(cgmes-substation-import)=
### Substation

For each substation (considering only the representative substation if they are connected by transformers) in the CGMES model a new substation is created in the PowSyBl grid model with the following attributes created as such:
- `Country` It is obtained from the `regionName` property as a first option, from `subRegionName` as second option. Otherwise, is assigned to `null`.
- `GeographicalTags` It is obtained from the `SubRegion` property.

(cgmes-voltage-level-import)=
### VoltageLevel

As for substations, for each voltage level (considering only the representative voltage level if they are connected by switches) in the CGMES model, a new voltage level is created in the PowSyBl grid model with the following attributes created as such:
- `NominalV` It is copied from the `nominalVoltage` property of the CGMES voltage level.
- `TopologyKind` It will be `NODE_BREAKER` or `BUS_BREAKER` depending on the level of detail of the CGMES grid model.
- `LowVoltageLimit` It is copied from the `lowVoltageLimit` property.
- `HighVoltageLimit` It is copied from the `highVoltageLimit` property.

(cgmes-connectivity-node-import)=
### ConnectivityNode

If the CGMES model is a node/breaker model then `ConnectivityNode` objects are present in the CGMES input files, and for each of them a new `Node` is created in the corresponding PowSyBl voltage level. A `Node` in the PowSyBl model is an integer identifier that is unique by voltage level.

If the import option `iidm.import.cgmes.create-busbar-section-for-every-connectivity-node` is `true` an additional busbar section is also created in the same voltage level. This option is used to debug the conversion and facilitate the comparison of the topology present in the CGMES input files and the topology computed by PowSyBl. The attributes of the busbar section are created as such:
- Identity attributes `Id` and `Name` are copied from the `ConnectivityNode`.
- `Node` The same `Node` assigned to the mapped `ConnectivityNode`.

(cgmes-topological-node-import)=
### TopologicalNode

If the CGMES model is defined at bus/branch detail, then `TopologicalNode` objects are used in the conversion, and for each of them a `Bus` is created in the PowSyBl grid model inside the corresponding voltage level container, at the PowSyBl bus/breaker topology level. The created `Bus` has the following attributes:
- Identity attributes `Id` and `Name` are copied from the `TopologicalNode`.
- `V` The voltage of the `TopologicalNode` is copied if it is valid (greater than `0`).
- `Angle` The angle the `TopologicalNode` is copied if the previous voltage is valid.

(cgmes-busbar-section-import)=
### BusbarSection

Busbar sections can be created in PowSyBl grid model only at node/breaker level.

CGMES Busbar sections are mapped to PowSyBl busbar sections only if CGMES is node/breaker and the import option `iidm.import.cgmes.create-busbar-section-for-every-connectivity-node` is set to `false`. In this case, a `BusbarSection` is created in the PowSyBl grid model for each `BusbarSection` of the CGMES model, with the attributes created as such:
- Identity attributes `Id` and `Name` are copied from the CGMES `BusbarSection`.
- `Node` A new `Node` in the corresponding voltage level.

(cgmes-energy-consumer-import)=
### EnergyConsumer

Every `EnergyConsumer` in the CGMES model creates a new `Load` in PowSyBl. The attributes are created as such:
- `P0`, `Q0` are set from CGMES values taken from `SSH`, `SV`, or `EQ` data depending on which are defined.
- `LoadType` It will be `FICTITIOUS` if the `Id` of the `energyConsumer` contains the pattern `fict`. Otherwise `UNDEFINED`.
- `LoadDetail` Additional information about conform and non-conform loads is added as an extension of the `Load` object (for more details about the [extension](../../grid_model/extensions.md#load-detail)).

The `LoadDetail` extension attributes depend on the `type` property of the `EnergyConsumer`. For a conform load:
- `withFixedActivePower` is always `0`.
- `withFixedReactivePower` is always `0`.
- `withVariableActivePower` is set to the Load `P0`.
- `withVariableReactivePower` is set to the Load `Q0`.

When the type is a non-conform load:
- `withFixedActivePower` is set to the Load `P0`.
- `withFixedReactivePower` is set to the Load `Q0`.
- `withVariableActivePower` is set to `0`.
- `withVariableReactivePower` is set to `0`.

(cgmes-energy-source-import)=
### EnergySource

An `EnergySource` is a generic equivalent for an energy supplier, with the injection given using load sign convention.

For each `EnergySource` object in the CGMES model a new PowSyBl `Load` is created, with attributes created as such:
- `P0`, `Q0` set from `SSH` or `SV` values depending on which are defined.
- `LoadType` It will be `FICTITIOUS` if the `Id` of the `energySource` contains the pattern `fict`. Otherwise `UNDEFINED`.

(cgmes-sv-injection-import)=
### SvInjection

CGMES uses `SvInjection` objects to report mismatches on calculated buses: they record the calculated bus injection minus the sum of the terminal flows. According to the documentation, the values will thus follow generator sign convention: positive sign means injection into the bus. Note that all the reference cases used for development follow load sign convention to report these mismatches, so we have decided to follow this load sign convention as a first approach.

For each `SvInjection` in the CGMES network model a new PowSyBl `Load` with attributes created as such:
- `P0`, `Q0` are set from `SvInjection.pInjection/qInjection`.
- `LoadType` is always set to `FICTITIOUS`.
- `Fictitious` is set to `true`.

(cgmes-equivalent-injection-import)=
### EquivalentInjection

The mapping of an `EquivalentInjection` depends on its location relative to the boundary area.

If the `EquivalentInjection` is outside the boundary area, it will be mapped to a PowSyBl `Generator`.

If the `EquivalentInjection` is at the boundary area, its regulating voltage data will be mapped to the generation data inside the PowSyBl `BoundaryLine` created at the boundary point and its values for `P`, `Q` will be used to define the BoundaryLine `P0`, `Q0`. Please note that the said `BoundaryLine` can be created from an [`ACLineSegment`](#aclinesegment), a [`Switch`](#switch-switch-breaker-disconnector-loadbreakswitch-protectedswitch-grounddisconnector-jumper),
an [`EquivalentBranch`](#equivalentbranch) or a [`PowerTransformer`](#powertransformer).

Attributes of the PowSyBl generator or of the PowSyBl boundary line generation are created as such:
- `MinP`/`MaxP` are copied from CGMES `minP`/`maxP` if defined, otherwise they are set to `-Double.MAX_VALUE`/`Double.MAX_VALUE`.
- `TargetP`/`TargetQ` are set from `SSH` or `SV` values depending on which are defined. CGMES values for `p`/`q` are given with load sign convention, so a change in sign is applied when copying them to `TargetP`/`TargetQ`.
- `TargetV` The `regulationTarget` property is copied if it is not equal to zero. Otherwise, the nominal voltage associated to the connected terminal of the `equivalentInjection` is assigned. For CGMES Equivalent Injections, the voltage regulation is allowed only at the point of connection.
- `VoltageRegulatorOn` It is assigned to `true` if both properties, `regulationCapability` and `regulationStatus` are `true` and the terminal is connected.
- `EnergySource` is set to `OTHER`.

(cgmes-ac-line-segment-import)=
### ACLineSegment

`ACLineSegments`' mapping depends on its location relative to the boundary area.

If the `ACLineSegment` is outside the boundary area, it will be mapped to a PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line).

If the `ACLineSegment` is completely inside the boundary area, if the boundaries are not imported, it is ignored. Otherwise, it is mapped to a PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line).

If the `ACLineSegment` has one side inside the boundary area and one side outside the boundary area, the importer checks if another branch is connected to the same [`TopologicalNode`](#topologicalnode) in the boundary area.
- If there is no other branch connected to this `TopologicalNode`, it will be mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line).
- If there are one or more other branches connected to this `TopologicalNode` and they all are in the same `SubGeographicalRegion`, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
- If there is exactly one other branch connected to this `TopologicalNode` in another `SubGeographicalRegion`, they will both be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line).
- If there are two or more other branches connected to this `TopologicalNode` in different `SubGeographicalRegions`:
  - If there are only two branches with their boundary terminal connected and in different `SubGeographicalRegion`, they will both be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line) and all other `ACLineSegments` will be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
  - Otherwise, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).

If the `ACLineSegment` is mapped to a PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line):
- `R` is copied from CGMES `r`
- `X` is copied from CGMES `x`
- `G1` is calculated as half of CGMES `gch` if defined, `0.0` otherwise
- `G2` is calculated as half of CGMES `gch` if defined, `0.0` otherwise
- `B1` is calculated as half of CGMES `bch`
- `B2` is calculated as half of CGMES `bch`

If the `ACLineSegment` is mapped to an unpaired PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line):
- `R` is copied from CGMES `r`
- `X` is copied from CGMES `x`
- `G` is copied from CGMES `gch` if defined, `0.0` otherwise
- `B` is copied from CGMES `bch`
- `PairingKey` is copied from the name of the `TopologicalNode` or the `ConnectivityNode` (respectively in `NODE-BREAKER` or `BUS-BRANCH`) inside boundaries
- `P0` is copied from CGMES `P` of the terminal at boundary side
- `Q0` is copied from CGMES `Q` of the terminal at boundary side

If the `ACLineSegment` is mapped to a paired PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line):
- `R` is copied from CGMES `r`
- `X` is copied from CGMES `x`
- `G1` is `0.0` is the boundary line is on side `ONE` of the Tie Line. If the boundary line is on side `TWO` of the Tie Line, it is copied from CGMES `gch` if defined, `0.0` otherwise.
- `G2` is `0.0` is the boundary line is on side `TWO` of the Tie Line. If the boundary line is on side `ONE` of the Tie Line, it is copied from CGMES `gch` if defined, `0.0` otherwise.
- `B1` is `0.0` is the boundary line is on side `ONE` of the Tie Line. If the boundary line is on side `TWO` of the Tie Line, it is copied from CGMES `bch`.
- `B2` is `0.0` is the boundary line is on side `TWO` of the Tie Line. If the boundary line is on side `ONE` of the Tie Line, it is copied from CGMES `bch`.
- `PairingKey` is copied from the name of the `TopologicalNode` or the `ConnectivityNode` (respectively in `NODE-BREAKER` or `BUS-BRANCH`) inside boundaries

(cgmes-equivalent-branch-import)=
### EquivalentBranch

Equivalent branches mapping depends on its location relative to the boundary area.

If the `EquivalentBranch` is outside the boundary area, it will be mapped to a PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line).

If the `EquivalentBranch` is completely inside the boundary area, if the boundaries are not imported, it is ignored. Otherwise, it is mapped to a PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line).

If the `EquivalentBranch` has one side inside the boundary area and one side outside the boundary area, the importer checks if another branch is connected to the same [`TopologicalNode`](#topologicalnode) in the boundary area.
- If there is no other branch connected to this `TopologicalNode`, it will be mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line).
- If there are one or more other branches connected to this `TopologicalNode` and they all are in the same `SubGeographicalRegion`, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
- If there is exactly one other branch connected to this `TopologicalNode` in another `SubGeographicalRegion`, they will both be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line).
- If there are two or more other branches connected to this `TopologicalNode` in different `SubGeographicalRegions`:
  - If there are only two branches connected with their boundary terminal connected and in different `SubGeographicalRegion`, they will both be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line) and all other `EquivalentBranches` will be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
  - Otherwise, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).

If the `EquivalentBranch` is mapped to a PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line):
- `R` is copied from CGMES `r`
- `X` is copied from CGMES `x`
- `G1` is `0.0`
- `G2` is `0.0`
- `B1` is `0.0`
- `B2` is `0.0`

If the `EquivalentBranch` is mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line):
- `R` is copied from CGMES `r`
- `X` is copied from CGMES `x`
- `G` is `0.0`
- `B` is `0.0`
- `PairingKey` is copied from the name of the `TopologicalNode` or the `ConnectivityNode` (respectively in `NODE-BREAKER` or `BUS-BRANCH`) inside boundaries
- `P0` is copied from CGMES `P` of the terminal at boundary side
- `Q0` is copied from CGMES `Q` of the terminal at boundary side

(cgmes-asynchronous-machine-import)=
### AsynchronousMachine

Asynchronous machines represent rotating machines whose shaft rotates asynchronously with the electrical field.
It can be motor or generator; no distinction is made for the conversion of these two types.

An `AsynchronousMachine` is mapped to a PowSyBl [`Load`](../../grid_model/network_subnetwork.md#load) with attributes created as described below:
- `P0`, `Q0` are set from CGMES values taken from `SSH` or `SV`data depending on which are defined. If there is no defined data, it is `0.0`.
- `LoadType` is `FICTITIOUS` if the CGMES ID contains "fict". Otherwise, it is `UNDEFINED`.

(cgmes-synchronous-machine-import)=
### SynchronousMachine

Synchronous machines represent rotating machines whose shaft rotates synchronously with the electrical field.
It can be motor or generator; no distinction is made for the conversion of these two types.

A `SynchronousMachine` is mapped to a PowSyBl [`Generator`](../../grid_model/network_subnetwork.md#generator) with attributes created as described below:
- `MinP` is set from `GeneratingUnit.minOperatingP` on the `GeneratingUnit` associated with the `SynchronousMachine`. If invalid, `MinP` is `-Double.MAX_VALUE`.
- `MaxP` is set from `GeneratingUnit.maxOperatingP` on the `GeneratingUnit` associated with the `SynchronousMachine`. If invalid, `MaxP` is `Double.MAX_VALUE`.
- `ratedS` is copied from CGMES `ratedS`. If it is strictly lower than 0, it is considered undefined.
- `EnergySource` is defined from the `GeneratingUnit` class of the `GeneratingUnit` associated with the `SynchronousMachine`
  - If it is a `HydroGeneratingUnit`, `EnergySource` is `HYDRO`
  - If it is a `NuclearGeneratingUnit`, `EnergySource` is `NUCLEAR`
  - If it is a `ThermalGeneratingUnit`, `EnergySource` is `THERMAL`
  - If it is a `WindGeneratingUnit`, `EnergySource` is `WIND`. Additionally, the `WindGeneratingUnit.windGenUnitType` value (`onshore` or `offshore`) is stored as an iIDM property `CGMES.windGenUnitType` of the generator.
  - If it is a `SolarGeneratingUnit`, `EnergySource` is `SOLAR`
  - Else, `EnergySource` is `OTHER`
- `TargetP`/`TargetQ` are set from `SSH` or `SV` values depending on which are defined. CGMES values for `p`/`q` are given with load sign convention, so a change in sign is applied when copying them to `TargetP`/`TargetQ`. If undefined, `TargetP` is set from CGMES `GeneratingUnit.initialP` from the `GeneratingUnit` associated to the `SynchronousMachine` and `TargetQ` is set to `0`.
- `isCondenser` is defined from the `SynchronousMachine.type`. If it contains `condenser` (`condenser`,
`generatorOrCondenser`, `motorOrCondenser`, `generatorOrMotorOrCondenser`), then the flag is set to `true`. Otherwise, it is set to `false`.

<span style="color: red">TODO reactive limits</span>

<span style="color: red">TODO regulation</span>

<span style="color: red">TODO normalPF</span>

(cgmes-equivalent-shunt-import)=
### EquivalentShunt

An `EquivalentShunt` is mapped to a PowSyBl linear [`ShuntCompensator`](../../grid_model/network_subnetwork.md#shunt-compensator). A linear shunt compensator has banks or sections with equal admittance values.
Its attributes are created as described below:
- `SectionCount` is `1` if the `EquivalentShunt` CGMES `Terminal` is connected, else it is `0`.
- `BPerSection` is copied from CGMES `b`
- `MaximumSectionCount` is set to `1`

(cgmes-external-network-injection-import)=
### ExternalNetworkInjection

External network injections are injections representing the flows from an entire external network.

An `ExternalNetworkinjection` is mapped to a PowSyBl [`Generator`](../../grid_model/network_subnetwork.md#generator) with attributes created as described below:
- `MinP` is copied from CGMES `minP`
- `MaxP` is copied from CGMES `maxP`
- `TargetP`/`TargetQ` are set from `SSH` or `SV` values depending on which are defined. CGMES values for `p`/`q` are given with load sign convention, so a change in sign is applied when copying them to `TargetP`/`TargetQ`. If undefined, they are set to `0`.
- `EnergySource` is set as `OTHER`

The [`Reference Priority`](../../grid_model/extensions.md#reference-priorities) extension is created from the `ExternalNetworkInjection.referencePriority` attribute in `SSH`.

<span style="color: red">TODO reactive limits</span>

<span style="color: red">TODO regulation</span>

(cgmes-linear-shunt-compensator-import)=
### LinearShuntCompensator

Linear shunt compensators represent shunt compensators with banks or sections with equal admittance values.

A `LinearShuntCompensator` is mapped to a PowSyBl [`ShuntCompensator`](../../grid_model/network_subnetwork.md#shunt-compensator) with `SectionCount` copied from CGMES SSH `sections` if present. If not, it is copied from CGMES `SvShuntCompensatorSections.sections` or `normalSections`.
The `SolvedSectionCount` is copied from `SvShuntCompensatorSections.sections` if the SV is imported, and left to `null` otherwise.
The created PowSyBl shunt compensator is linear, and its attributes are defined as described below:
- `BPerSection` is copied from CGMES `bPerSection` if defined. Else, it is `Float.MIN_VALUE`.
- `GPerSection` is copied from CGMES `gPerSection` if defined. Else, it is left undefined.
- `MaximumSectionCount` is copied from CGMES `maximumSections`.

<span style="color: red">TODO regulation</span>

(cgmes-nonlinear-shunt-compensator-import)=
### NonlinearShuntCompensator

Non-linear shunt compensators represent shunt compensators with banks or section admittance values that differ.

A `NonlinearShuntCompensator` is mapped to a PowSyBl [`ShuntCompensator`](../../grid_model/network_subnetwork.md#shunt-compensator) with `SectionCount` copied from CGMES SSH `sections` if present. If not, it is copied from CGMES `SvShuntCompensatorSections.sections` or `normalSections`.
The `SolvedSectionCount` is copied from `SvShuntCompensatorSections.sections` if the SV is imported, and left to `null` otherwise.
The created PowSyBl shunt compensator is non-linear and has as many `Sections` as there are `NonlinearShuntCompensatorPoint` associated with the `NonlinearShuntCompensator` it is mapped to.

Sections are created from the lowest CGMES `sectionNumber` to the highest and each section has its attributes created as described below:
- `B` is calculated as the sum of all CGMES `b` of `NonlinearShuntCompensatorPoints` with `sectionNumber` lower or equal to its `sectionNumber`
- `G` is calculated as the sum of all CGMES `g` of `NonlinearShuntCompensatorPoints` with `sectionNumber` lower or equal to its `sectionNumber`

<span style="color: red">TODO regulation</span>

(cgmes-operational_limit-import)=
### OperationalLimits

OperationalLimits model a specification of limits associated with equipments.

#### OperationalLimitSet

A CGMES `OperationalLimitSet` is a set of `OperationalLimit` associated with equipment or terminal. It is mapped to a PowSyBl [`OperationalLimitsGroup`](../../grid_model/additional.md#limit-group-collection).

Just like CGMES allows to attach multiple `OperationalLimitSet` on the same equipment or terminal, PowSyBl stores a collection of `OperationalLimitsGroup` for every 
[`Line`](../../grid_model/network_subnetwork.md#line) side, [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line) and [`ThreeWindingTransformer.Leg`](../../grid_model/network_subnetwork.md#three-winding-transformer-leg).

The same way a CGMES `OperationalLimitSet` may contain `OperationalLimit` of different subclasses, a PowSyBl `OperationalLimitsGroup` may have multipe non-null `LoadingLimits`.

If there is only one `OperationalLimitsGroup` on an end, it automatically gets to be selected (active). However, if there is multiple groups, none is selected: the user has to choose which set is active.

#### OperationalLimit

A CGMES `OperationalLimit` is an abstract class that represent different kinds of limits: current, active power or apparent power.
The collection of the same subclass of CGMES `OperationalLimit` in the set is mapped to a PowSyBl [`LoadingLimits`](../../grid_model/additional.md#loading-limits) as follows:
- The collection of CGMES `CurrentLimit` in the `OperationalLimitSet` is mapped to the `currentLimits` attribute of the PowSyBl `OperationalLimitsGroup` corresponding to the set.
- The collection of CGMES `ActivePowerLimit` in the `OperationalLimitSet` is mapped to the `activePowerLimits` attribute of the PowSyBl `OperationalLimitsGroup` corresponding to the set.
- The collection of CGMES `ApparentPowerLimit` in the `OperationalLimitSet` is mapped to the `apparentPowerLimits` attribute of the PowSyBl `OperationalLimitsGroup` corresponding to the set.

A particular CGMES `OperationalLimit` is mapped differently depending on its associated CGMES `OperationalLimitType`:
- A permanent limit (`OperationalLimitType.limitType` is `LimitTypeKind.patl`) is mapped as follows:
    - PowSyBl `LoadingLimits.permanentLimit` is copied from CGMES `OperationalLimit.value`
- A temporary limit (`OperationalLimitType.limitType` is `LimitTypeKind.tatl`) is mapped as follows:
    - A new entry is created in PowSyBl `LoadingLimits.temporaryLimits`
    - `name` is copied from `OperationalLimit.name`
    - `value` is copied from `OperationalLimit.value`
    - `acceptableDuration` is copied from `OperationalType.acceptableDuration`

(cgmes-power-transformer-import)=
### PowerTransformer

Power transformers represent electrical devices consisting of two or more coupled windings, each represented by a `PowerTransformerEnd`. PowSyBl only supports `PowerTransformers` with two or three windings.

#### PowerTransformer with two PowerTransformerEnds

If a `PowerTransformer` has two `PowerTransformerEnds`, both outside the boundary area, it is mapped to a PowSyBl [`TwoWindingsTransformer`](../../grid_model/network_subnetwork.md#two-winding-transformer).
Please note that in this case, if `PowerTransformerEnds` are in different substations, the substations are merged into one.

If a `PowerTransformer` has two `PowerTransformerEnds`, both completely inside the boundary area, and if the boundary area is not imported, the `PowerTransformer` is ignored. Otherwise, it is mapped to a PowSyBl [`TwoWindingsTransformer`](../../grid_model/network_subnetwork.md#two-winding-transformer).

If the `PowerTransformer` has one `PowerTransformerEnd` inside the boundary area and the other outside the boundary area, the importer checks if another branch is connected to the same [`TopologicalNode`](#topologicalnode) in the boundary area.
- If there is no other connected to this `TopologicalNode`, it is mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line).
- If there is one or more other branches connected to this `TopologicalNode` and they are all in the same `SubGeographicalRegion`, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
- If there is exactly one other branch connected to this `TopologicalNode` in another `SubGeographicalRegion`, they will both be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line).
- If there are two or more other branches connected to this `TopologicalNode` in different `SubGeographicalRegions`:
  - If there are only two branches with their boundary terminal connected and in different `SubGeographicalRegion`, they will both be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line) and all other `EquivalentBranches` will be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
  - Otherwise, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).

In every case, a `PowerTransformer` with two `PowerTransformerEnds` is mapped to an intermediary model that corresponds to a PowSyBl [`TwoWindingsTransformer`](../../grid_model/network_subnetwork.md#two-winding-transformer).
For more information about this conversion, please look at the classes [`InterpretedT2xModel`](https://github.com/powsybl/powsybl-core/blob/main/cgmes/cgmes-conversion/src/main/java/com/powsybl/cgmes/conversion/elements/transformers/InterpretedT2xModel.java)
and [`ConvertedT2xModel`](https://github.com/powsybl/powsybl-core/blob/main/cgmes/cgmes-conversion/src/main/java/com/powsybl/cgmes/conversion/elements/transformers/ConvertedT2xModel.java).

If the `PowerTransformer` is finally mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line), its structural attributes (`R`, `X`, `G` and `B`) are calculated from the intermediary model's attributes, and the ratio from its ratio tap changer and/or its phase tap changer.
`P0` and `Q0` are set from CGMES `P` and `Q` values at boundary side; `PairingKey` is copied from the name of the `TopologicalNode` or the `ConnectivityNode` (respectively in `NODE-BREAKER` or `BUS-BRANCH`) inside boundaries.

If the `PowerTransformer` is finally mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line), its attributes are calculated using a standard $$\pi$$ model with distributed parameters.

#### PowerTransformer with three PowerTransformerEnds

A `PowerTransformer` with three `PowerTransformerEnds` is mapped to a PowSyBl [`ThreeWindingsTransformer`](../../grid_model/network_subnetwork.md#three-winding-transformer).
Please note that in this case, if `PowerTransformerEnds` are in different substations, the substations are merged into one.

For more information about this conversion, please look at the classes [`InterpretedT3xModel`](https://github.com/powsybl/powsybl-core/blob/main/cgmes/cgmes-conversion/src/main/java/com/powsybl/cgmes/conversion/elements/transformers/InterpretedT3xModel.java)
and [`ConvertedT3xModel`](https://github.com/powsybl/powsybl-core/blob/main/cgmes/cgmes-conversion/src/main/java/com/powsybl/cgmes/conversion/elements/transformers/ConvertedT3xModel.java).

(cgmes-series-compensator-import)=
### SeriesCompensator

Series compensators represent series capacitors or reactors or AC transmission lines without charging susceptance.

If a `SeriesCompensator` has both its ends inside the same voltage level, it is mapped to a PowSyBl [`Switch`](../../grid_model/network_subnetwork.md#breakerswitch). In this case,
all its CGMES electrical attributes are ignored. It is considered as closed, fictitious and, if it is in a node-breaker voltage level, retained. Its `SwitchKind` is `BREAKER`.

If a `SeriesCompensator` has its ends inside different voltage levels, it is mapped to a PowSyBl [`Line`](../../grid_model/network_subnetwork.md#line) with attributes as described below:
- `R` is copied from CGMES `r`
- `X` is copied from CGMES `x`
- `G1`, `G2`, `B1` and `B2` are set to `0`

(cgmes-static-var-compensator-import)=
### StaticVarCompensator

Static VAR compensators represent a facility for providing variable and controllable shunt reactive power.

A `StaticVarCompensator` is mapped to a PowSyBl [`StaticVarCompensator`](../../grid_model/network_subnetwork.md#static-var-compensator) with attributes as described below:
- `Bmin` is calculated from CGMES `inductiveRating`: if it is defined and not equals to `0`, `Bmin` is `1 / inductiveRating`. Else, it is `-Double.MAX_VALUE`.
- `Bmax` is calculated from CGMES `capacitiveRating`: if it defined and not equals to `0`, `Bmax` is `1 / capacitiveRating`. Else, it is `Double.MAX_VALUE`.

A PowSyBl [`VoltagePerReactivePowerControl`](../../grid_model/extensions.md#voltage-per-reactive-power-control) extension is also created from the CGMES `StaticVarCompensator` and linked to the PowSyBl `StaticVarCompensator` with its `slope` attribute copied from CGMES `slope` if the latter is `0` or positive.

<span style="color: red">TODO regulation</span>

(cgmes-switch-import)=
### Switch (Switch, Breaker, Disconnector, LoadBreakSwitch, ProtectedSwitch, GroundDisconnector, Jumper)

Switches, breakers, disconnectors, load break switches, protected switches, jumpers and ground disconnectors are
all imported in the same manner. For convenience purposes, we will now use `Switch` as a say but keep in mind that this section is valid for all these CGMES classes.

If the `Switch` has its ends both inside the same voltage level, it is mapped to a PowSyBl [`Switch`](../../grid_model/network_subnetwork.md#breakerswitch) with attributes as described below:
- `SwitchKind` is defined depending on the CGMES class
  - If it is a CGMES `Breaker`, `Switch` or `ProtectedSwitch`, it is `BREAKER`
  - If it is a CGMES `Disconnector`, `GroundDisconnector` or `Jumper` it is `DISCONNECTOR`
  - If it is a CGMES `LoadBreakSwitch`, it is `LOAD_BREAK_SWITCH`
- `Retained` is copied from CGMES `retained` if defined in node-breaker. Else, it is `false`.
- `Open` is copied from CGMES SSH `open` if defined. Else, it is copied from CGMES `normalOpen`. If neither are defined, it is `false`.

If the CGMES `Switch` has its ends in different voltage levels inside the same IGM, it is mapped to a [`Switch`](../../grid_model/network_subnetwork.md#breakerswitch) but the voltage levels, and potentially the substations, that contain its ends are merged: they are mapped to only one voltage level and/or substation.
The created PowSyBl `Switch` has its attributes defined as described above.

If the `Switch` has one side inside the boundary area and the other side outside the boundary area, the importer checks if another branch is connected to the same CGMES [`TopologicalNode`](#topologicalnode) in the boundary area.
- If there is no other branch connected to this `TopologicalNode`, it will be mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line).
- If there are one or more other branches connected to this `TopologicalNode` and they all are in the same `SubGeographicalRegion`, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
- If there is exactly one other branch connected to this `TopologicalNode` in another `SubGeographicalRegion`, they will both be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line).
- If there are two or more other branches connected to this `TopologicalNode` in different `SubGeographicalRegions`:
  - If there are only two branches with their boundary terminal connected and in different `SubGeographicalRegion`, they will both mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line), which are part of the same PowSyBl [`TieLine`](../../grid_model/network_subnetwork.md#tie-line) and all other `EquivalentBranches` will be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).
  - Otherwise, they will all be mapped to PowSyBl [`BoundaryLines`](../../grid_model/network_subnetwork.md#boundary-line).

If the CGMES `Switch` is mapped to a PowSyBl [`BoundaryLine`](../../grid_model/network_subnetwork.md#boundary-line), its attributes are as described below:
- `R`, `X`, `G`, `B` are `0.0`;
- `PairingKey` is copied from the name of the `TopologicalNode` or the `ConnectivityNode` (respectively in `NODE-BREAKER` or `BUS-BRANCH`) inside boundaries;
- `P0` is copied from CGMES `P` of the terminal at boundary side;
- `Q0` is copied from CGMES `Q` of the terminal at boundary side

(cgmes-control-area-import)=
### Control areas

CGMES control areas (objects of class `ControlArea`) are mapped directly to PowSyBl objects of type `Area`.

The control area CGMES `type` is copied as a string in the `areaType` attribute of the PowSyBl `Area`. The CGMES `netInterchange` is copied to the PowSyBl `interchangeTarget`. If CGMES `pTolerance` is defined, its value is copied to a new property named `pTolerance`. Finally, if an attribute `entsoe:IdentifiedObject.energyIdentCodeEic` is found for the CGMES control area, it is added as an alias with `aliasType == "energyIdentCodeEic"`.

The CGMES control area tie flows (objects of class `TieFlow`) are mapped to PowSyBl `Area` boundary items. 
Boundary items can be terminals (if the corresponding CGMES point can be mapped to a PowSyBl `Terminal`) or boundaries, when the corresponding CGMES point is the boundary side of a boundary line in PowSyBl.

(cgmes-reduced-dc-model-import)=
### Reduced DC model

The reduced DC model allows the support of the following simple DC configurations:
- Monopole with ground return.
- Monopole with metallic return.
- Bipole with dedicated metallic return (DMR).
- Bipole without DMR.

In the above point-to-point configurations, each `DCConverterUnit` can contain
1 CGMES `ACDCConverter` (1* 12-pulse bridge) or 2 CGMES `ACDCConverter` (2* 6-pulses bridges).

Other configurations such as back-to-back, multi-terminal or hybrid aren't supported with the reduced DC model.
If one of these complex DC configurations is to be imported, it is required to set the optional parameter
`iidm.import.cgmes.use-detailed-dc-model` to `true`.

Each valid DC configuration is mapped to PowSyBl as follows:
- 1 CGMES `ACDCConverter` is always mapped to 1 PowSyBl `HvdcConverterStation`:
  - CGMES subclass `CsConverter` is mapped to PowSyBl subclass `LccConverterStation`.
  - CGMES subclass `VsConverter` is mapped to PowSyBl subclass `VscConverterStation`.
- 1 or 2 CGMES `DCLineSegment` are mapped to 1 or 2 `HvdcLine`.
  - See table below that shows when dc lines are merged or split.

| Configuration                                   | Number of converters<br/>(CGMES or PowSyBl) | Number of<br/>CGMES DCLineSegment | Number of<br/>PowSyBl HvdcLine |
|-------------------------------------------------|---------------------------------------------|-----------------------------------|--------------------------------|
| Monopole, metallic return                       | 1                                           | 2                                 | 1                              |
| Monopole, ground return,<br/>1 bridge per unit  | 1                                           | 1                                 | 1                              |
| Monopole, ground return,<br/>2 bridges per unit | 2                                           | 1                                 | 2                              |
| Bipole                                          | 2                                           | 2 (*)                             | 2                              |
| Bipole, 2 bridges per unit                      | 4                                           | 2 (*)                             | 4                              |

- (*) The DMR is never considered for the mapping since no flow runs through it.

The merging or splitting of dc lines is necessary to always end up with triplets:
`HvdcConverterStation` (side 1) + `HvdcLine` + `HvdcConverterStation` (side 2) in PowSyBl.

The detail mapping of the classes is detailed below.

#### DCLineSegment

The mapping of CGMES `DCLineSegment` to PowSyBl `HvdcLine` isn't done in isolation, but always in association with the `ACDCConverter` on each side it is connected to.

The PowSyBl `R` value is mapped as follows:
- If the CGMES to PowSyBl cardinality is 1 to 1, the PowSyBl `R` value is copied from CGMES EQ `r`.
- If the CGMES to PowSyBl cardinality is 2 to 1, the PowSyBl `R` value is the sum of the CGMES EQ `r`: $R = r_{1} + r_{2}$
- If the CGMES to PowSyBl cardinality is 1 to 2, each PowSyBl `R` is equal to half the CGMES EQ `r`: $R_{1} = R_{2} = \frac{r}{2}$

The PowSyBl `NominalV` is copied from side 1 converter CGMES EQ `ACDCConverter.ratedUdc`.

The PowSyBl `ConvertersMode` is determined from the 2 neighbouring `ACDCConverter`:
- If one of the CGMES SSH `ACDCConverter.targetPpcc` is set and has a positive value,
or in the case of LCC lines if one of the CGMES SSH `CsConverter.operatingMode` is set to `CsOperatingModeKind.rectifier`,
then this converter is the rectifier, and the one on the other side is the inverter.
- If one of the CGMES SSH `ACDCConverter.targetPpcc` is set and has a negative value,
  or in the case of LCC lines if one of the CGMES SSH `CsConverter.operatingMode` is set to `CsOperatingModeKind.inverter`,
  then this converter is the inverter, and the one on the other side is the rectifier.
- Based on above results and on which side each converter is located, the PowSyBl `ConvertersMode` is then computed to `SIDE_1_RECTIFIER_SIDE_2_INVERTER` or `SIDE_1_INVERTER_SIDE_2_RECTIFIER`.
In case the information couldn't be retrieved, for example in the case of an EQ only import, the default mode is set to `SIDE_1_RECTIFIER_SIDE_2_INVERTER`.

Similarly, the PowSyBl `ActivePowerSetpoint` is determined from the 2 neighbouring `ACDCConverter`:
- If the CGMES SSH rectifier's `ACDCConverter` defines a `ACDCConverter.targetPpcc`, then the PowSyBl `ActivePowerSetpoint` is copied from it.
- If the CGMES SSH inverter's `ACDCConverter` defines a `ACDCConverter.targetPpcc`, this value is brought back to the rectifier's side, by adding losses all along the line.
See `ACDCConverter` mapping for the calculation detail.
- In case the information couldn't be retrieved, for example in the case of an EQ only import, the default value is `0.0`.

The PowSyBl `MaxP` is set to 120% of `ActivePowerSetpoint`.

#### ACDCConverter

The mapping of CGMES `ACDCConverter` to PowSyBl `HvdcConverterStation` isn't done in isolation, but always in association with the `DCLineSegment`
it is connected to and the `ACDCConverter` on the other side of the line.

The PowSyBl `LossFactor` is computed from CGMES SSH `ACDCConverter.targetPpcc` values and CGMES SV `poleLossP` values.
It is sufficient for one of the converter to define a `targetPpcc` to be able to calculate the AC and DC active powers all along the line:
- If `ACDCConverter.targetPpcc` is defined by CGMES SSH rectifier's `ACDCConverter`, then:
  - $P_{AC, rectifier} = targetPpcc$
  - $P_{DC, rectifier} = P_{AC, rectifier} - poleLossP_{rectifier}$
  - $P_{DC, inverter} = -1 \times (P_{DC, rectifier} - resistiveLosses)$, where $resistiveLosses = R * idc²$ and $idc = \frac{P_{DC, rectifier}}{NominalV}$
  - $P_{AC, inverter} = P_{DC, inverter} + poleLossP_{inverter}$
- If `ACDCConverter.targetPpcc` is defined by CGMES SSH inverter's `ACDCConverter`, then:
  - $P_{AC, inverter} = targetPpcc$
  - $P_{DC, inverter} = P_{AC, inverter} - poleLossP_{inverter}$
  - $P_{DC, rectifier} = abs(P_{DC, inverter}) + resistiveLosses$, where $resistiveLosses = R * idc²$ and $idc = \frac{NominalV - \sqrt{NominalV^2 - 4 \times R \times abs(P_{DC, inverter})}}{2 \times R}$
  - $P_{AC, rectifier} = P_{DC, rectifier} + poleLossP_{rectifier}$
- Once these active power have been calculated, the PowSyBl `LossFactor` is computed as follows:
  - $LossFactor_{rectifier} = \frac{poleLossP_{rectifier}}{P_{AC, rectifier}}$
  - $LossFactor_{inverter} = \frac{poleLossP_{inverter}}{abs(P_{DC, inverter})}$
  - In case the calculations can't be evaluated, for example in the case of an EQ only import, the default value is `0.0`.

The PowSyBl `LccConverterStation` `PowerFactor` is calculated from the CGMES SSH `ACDCConverter.p` and `ACDCConverter.q` values:
  - $PowerFactor = \frac{p}{\sqrt{p² + q²}}$
  - In case the calculations can't be evaluated, for example in the case of an EQ only import, the default value is `0.8`.


(cgmes-detailed-dc-model-import)=
### Detailed DC model

In order to import CGMES DC objects into the IIDM detailed DC model, it is required to set the optional parameter
`iidm.import.cgmes.use-detailed-dc-model` to `true`.

The following CGMES classes are read and imported: `DCNode`, `DCTopologicalNode`, `DCLineSegment`, `DCSwitch`, `DCBreaker`, `DCDisconnector`,
`DCGround`, `CsConverter`, `VsConverter`.

#### DCNode, DCTopologicalNode

If the CGMES model is a node/breaker one, then CGMES `DCNode` are imported into PowSyBl [`DcNode`](../../grid_model/network_subnetwork.md#dc-node),
and CGMES `DCTopologicalNode` are discarded. If the CGMES model is a bus/branch one, then CGMES `DCTopologicalNode` are imported into PowSyBl `DcNode`.
Attribute mapping is:
- `NominalV` is copied from EQ `ratedUdc` of a CGMES `ACDCConverter` which is located in the same `DCConverterUnit` as the `DCNode`.

#### DCLineSegment

CGMES `DCLineSegment` are imported into PowSyBl [`DcLine`](../../grid_model/network_subnetwork.md#dc-line), with attribute:
- `R` is copied from EQ `resistance`.

#### DCSwitch, DCBreaker, DCDisconnector

All CGMES `DCSwitch` are imported into PowSyBl [`DcSwitch`](../../grid_model/network_subnetwork.md#dc-switch), with attributes described as follow:
- `Kind` is defined depending on the CGMES class: it is `BREAKER` for CGMES `DCBreaker`, and it is `DISCONNECTOR` for CGMES `DCSwitch` and `DCDisconnector`.
- `Open` is defined depending on the associated CGMES `DCTerminal`: if both have SSH `connected` set to `true`, then it is `false`, otherwise it is `true`.

#### DCGround

CGMES `DCGround` are imported into PowSyBl [`DcGround`](../../grid_model/network_subnetwork.md#dc-ground), with attribute:
- `R` is copied from EQ `r`.

#### ACDCConverter (CsConverter, VsConverter)

CGMES `CsConverter` are imported into PowSyBl [`LineCommutatedConverter`](../../grid_model/network_subnetwork.md#line-commutated-converter),
and `VsConverter` into [`VoltageSourceConverter`](../../grid_model/network_subnetwork.md#voltage-source-converter).
Common [`AC/DC Converter`](../../grid_model/network_subnetwork.md#acdc-converter) attributes are mapped as follows:
- `IdleLoss` is copied from EQ `idleLoss`.
- `SwitchingLoss` is copied from EQ `switchingLoss`.
- `ResistiveLoss` is copied from EQ `resistiveLoss`.
- `PccTerminal` is copied from EQ `PccTerminal`.
- `ControlMode` is `P_PCC` if SSH `pPccControl` is `activePower` (CSC) or `pPcc` (VSC), else it is `V_DC` if `pPccControl` is `dcVoltage` (CSC) or `udc` (VSC).
- `TargetP` is copied from SSH `targetPpcc`.
- `TargetVdc` is copied from SSH `targetUdc`.

Specific `CsConverter` attributes are mapped as follows:
- `ReactiveModel` is always set to `FIXED_POWER_FACTOR`.
- `PowerFactor` is calculated from SSH `p` and `q` as $\left|{\frac{p}{\sqrt{p^2 + q^2}}}\right|$.
If p and q are equal to 0, the power factor is calculated with $Q = 0.5P$, which gives the value 0.89443.

Specific `VsConverter` attributes are mapped as follows:
- `VoltageRegulatorOn` is set to `true` if SSH `qPccControl` is set to `voltagePcc`, else it is `false`.
- `VoltageSetpoint` is copied from SSH `targetUpcc`.
- `ReactivePowerSetpoint` is copied from SSH `targetQpcc`.

## Extensions

The CIM-CGMES format contains more information than what the `iidm` grid model needs for calculation. The additional data that are needed to export a network in CIM-CGMES format are stored in several extensions.

(cgmes-boundary-line-boundary-node-import)=
### CGMES boundary line boundary node

This extension is used to add some CIM-CGMES characteristics to boundary lines.


| Attribute                             | Type    | Unit | Required | Default value | Description                                                         |
|---------------------------------------|---------|------|----------|---------------|---------------------------------------------------------------------|
| hvdc status                           | boolean | -    | no       | false         | Indicates if the boundary line is associated with a DC Xnode or not |
| Line Energy Identification Code (EIC) | String  | -    | no       | -             | The EIC of the boundary line if it exists                           |

This extension is provided by the `com.powsybl:powsybl-cgmes-extensions` module.

(cgmes-line-boundary-node-import)=
### CGMES line boundary node

This extension is used to add some CIM-CGMES characteristics to tie lines.

| Attribute                             | Type    | Unit | Required | Default value | Description                                                         |
|---------------------------------------|---------|------|----------|---------------|---------------------------------------------------------------------|
| hvdc status                           | boolean | -    | no       | false         | Indicates if the boundary line is associated with a DC Xnode or not |
| Line Energy Identification Code (EIC) | String  | -    | no       | -             | The EIC of the boundary line EIC if it exists                       |

This extension is provided by the `com.powsybl:powsybl-cgmes-extensions` module.

(cgmes-tap-changers-import)=
### CGMES Tap Changers

<span style="color: red">TODO</span>

The `TapPosition` of the IIDM `TapChanger` is copied from the CGMES SSH `step` if present. If not, it is copied from CGMES `SVtapStep` or `normalStep` from EQ.
The `SolvedTapPosition` is copied from `SVtapStep` if the SV is imported, and left to `null` otherwise.

(cgmes-metadata-models-import)=
### CGMES metadata models

This extension is attached to a Network and is used to store the metadata information about the imported CGMES dataset.
The extension consists of a collection of `CgmesMetadataModel` objects, one per CGMES instance file or _subset_,
that hold the metadata information present in the `FullModel` tag in the header of the CGMES instance file.

| Attribute            | Type          | Unit | Required | Default value      | Description                                                                                    |
|----------------------|---------------|------|----------|--------------------|------------------------------------------------------------------------------------------------|
| id                   | String        | -    | no       | -                  | Unique identifier of the model                                                                 |
| subset               | CgmesSubset   | -    | yes      | -                  | The imported instance file<br/>(EQUIPMENT, TOPOLOGY, STEADY_STATE_HYPOTHESIS, STATE_VARIABLES) |
| description          | String        | -    | no       | \<subset\> + Model | The description of the model and explanation of the purpose                                    |
| version              | int           | -    | no       | 1                  | The version number of the model                                                                |
| modelingAuthoritySet | String        | -    | yes      | -                  | The organisation role which is the source of the model                                         |
| profiles             | Set\<String\> | -    | no       | -                  | The profiles included in this subset                                                           |
| dependentOn          | Set\<String\> | -    | no       | -                  | References to other models this model depends on                                               |
| supersedes           | Set\<String\> | -    | no       | -                  | References to other models this model supsersedes                                              |

Example of code to read the extension and retrieve the modeling authority set assuming the network has been imported from a CGMES datasource:

```java
CgmesMetadataModels models = network.getExtension(CgmesMetadataModels.class);
CgmesMetadataModel eqModel = models.getModelForSubset(CgmesSubset.EQUIPMENT).orElseThrow();
String modelingAuthoritySet = eqModel.getModelingAuthoritySet();
```

This extension is provided by the `com.powsybl:powsybl-cgmes-extensions` module.

(cgmes-cim-characteristics-import)=
### CIM characteristics

This extension is attached to a network and is used to store characteristics about the imported CGMES dataset.

| Attribute    | Type              | Unit | Required | Default value      | Description                                                                             |
|--------------|-------------------|------|----------|--------------------|-----------------------------------------------------------------------------------------|
| cimVersion   | int               | -    | yes      | -                  | Version number of imported dataset: 16 for CIM16/CGMES 2.4.15, 100 for CIM100/CGMES 3.0 |
| topologyKind | CgmesTopologyKind | -    | yes      | -                  | Topology kind: NODE_BREAKER or BUS_BRANCH                                               |

Please note that the topologyKind attribute reflects how the dataset has been considered:
if the `iidm.import.cgmes.import-node-breaker-as-bus-breaker` import parameter has been set to `true`, topologyKind will be `BUS_BRANCH`, even if the network has `NODE_BREAKER` model details.

Example of code to read the extension and retrieve the topology kind assuming the network has been imported from a CGMES datasource:

```java
CimCharacteristics cimCharacteristics = network.getExtension(CimCharacteristics.class);
CgmesTopologyKind topologyKind = cimCharacteristics.getTopologyKind();
```

This extension is provided by the `com.powsybl:powsybl-cgmes-extensions` module.

(cgmes-base-voltage-mapping-import)=
### Base voltage mapping

This extension is attached to a network and is used to store information about BaseVoltage of the imported CGMES dataset.
The extension consists of a collection of `BaseVoltageSource` objects, indexed by nominal voltage, with the following attributes:

| Attribute | Type   | Unit | Required | Default value      | Description                                                                    |
|-----------|--------|------|----------|--------------------|--------------------------------------------------------------------------------|
| id        | String | -    | yes      | -                  | The rdf:ID of the CGMES BaseVoltage                                            |
| nominalV  | double | kV   | yes      | -                  | The CGMES BaseVoltage's nominal voltage                                        |
| source    | Source | -    | yes      | -                  | The kind of grid model containing the BaseVoltage definition (IGM or BOUNDARY) |

Example of code to read the extension and retrieve the source of the 400kV base voltage assuming the network has been imported from a CGMES datasource:

```java
BaseVoltageMapping bvMapping = network.getExtension(BaseVoltageMapping.class);
BaseVoltageMapping.BaseVoltageSource bvSource = bvMapping.getBaseVoltages().get(400.0);
Source source = bvSource.getSource();
```

This extension is provided by the `com.powsybl:powsybl-cgmes-extensions` module.

(cgmes-model-import)=
### CGMES model

[![Javadoc](https://img.shields.io/badge/-javadoc-blue.svg)](https://javadoc.io/doc/com.powsybl/powsybl-core/latest/com/powsybl/cgmes/conversion/CgmesModelExtension.html)

This extension provides access to the PowSyBl CGMES Network Model implemented with a triplestore.

Note that in order for this extension to be present, the corresponding property
`iidm.import.cgmes.store-cgmes-model-as-network-extension` must be set to true.

Exemple of code to read the extension and retrieve the substations in the CGMES input files:

```java
CgmesModelExtension cgmesModel = network.getExtension(CgmesModelExtension.class);
PropertyBags substationBags = cgmesModel.getCgmesModel().substations();
```

This extension is provided by the `com.powsybl:powsybl-cgmes-conversion` module.

(cgmes-conversion-context-import)=
### CGMES conversion context

[![Javadoc](https://img.shields.io/badge/-javadoc-blue.svg)](https://javadoc.io/doc/com.powsybl/powsybl-core/latest/com/powsybl/cgmes/conversion/CgmesConversionContextExtension.html)

This extension is useful for external validation of the mapping made between CGMES and IIDM.

Note that in order for this extension to be present, the corresponding property
`iidm.import.cgmes.store-cgmes-conversion-context-as-network-extension` must be set to true.

Exemple of code to read the extension and retrieve the naming strategy:

```java
CgmesConversionContextExtension cgmesConversionContext = network.getExtension(CgmesConversionContextExtension.class);
NamingStrategy namingStrategy = cgmesConversionContext.getContext().namingStrategy();
```

This extension is provided by the `com.powsybl:powsybl-cgmes-conversion` module.

(cgmes-import-options)=
## Options

These properties can be defined in the configuration file in the [import-export-parameters-default-value](../../user/configuration/import-export-parameters-default-value.md) module.


**iidm.import.cgmes.boundary-location**<br>
Optional property that defines the directory path where the CGMES importer can find the boundary files (`EQBD` and `TPBD` profiles) if they are not present in the imported zip file. By default, its value is `<ITOOLS_CONFIG_DIR>/CGMES/boundary`.
This property can also be used at CGMES export if the network was not imported from a CGMES to indicate the boundary files that should be used for reference.

**iidm.import.cgmes.convert-boundary**<br>
Optional property that defines if the equipment located inside the boundary is imported as part of the network. Used for debugging purposes. `false` by default.

**iidm.import.cgmes.convert-sv-injections**<br>
Optional property that defines if `SvInjection` objects are converted to IIDM loads. `true` by default.

**iidm.import.cgmes.create-active-power-control-extension**<br>
Optional property that defines if active power control extensions are created for the converted generators. `true` by default. If `true`, the extension will be created for the CGMES `SynchronousMachines` with the attribute `normalPF` defined. For these generators, the `normalPF` value will be saved as the `participationFactor` and the flag `participate` set to `true`.

**iidm.import.cgmes.create-busbar-section-for-every-connectivity-node**<br>
Optional property that defines if the CGMES importer creates an [IIDM Busbar Section](../../grid_model/network_subnetwork.md#busbar-section) for each CGMES connectivity node. Used for debugging purposes. `false` by default.

**iidm.import.cgmes.create-fictitious-switches-for-disconnected-terminals-mode**<br>
Optional property that defines if fictitious switches are created when terminals are disconnected in CGMES node-breaker networks.
Three modes are available:
- `ALWAYS`: fictitious switches are created at every disconnected terminal.
- `ALWAYS_EXCEPT_SWITCHES`: fictitious switches are created at every disconnected terminal that is not a terminal of a switch.
- `NEVER`: no fictitious switches are created at disconnected terminals.

The default value is `ALWAYS`.

**iidm.import.cgmes.decode-escaped-identifiers**<br>
Optional property that defines if identifiers containing escaped characters are decoded when CGMES files are read. `true` by default.

**iidm.import.cgmes.ensure-id-alias-unicity**<br>
Optional property that defines if IDs' and aliases' unicity is ensured during CGMES import. If it is set to `true`, identical CGMES IDs will be modified to be unique. If it is set to `false`, identical CGMES IDs will throw an exception. `false` by default.

**iidm.import.cgmes.import-control-areas**<br>
Optional property that defines if control areas must be imported or not. `true` by default.

**iidm.import.cgmes.naming-strategy**<br>
Optional property that defines which naming strategy is used to transform CGMES identifiers to IIDM identifiers. Currently, all naming strategies assign CGMES Ids directly to IIDM Ids during import, without any transformation. The default value is `identity`.
You can also define a custom naming strategy by implementing the `NamingStrategy` interface on your own project and declare
a `NamingStrategyProvider` that can be automatically discovered. Then in this parameter, you can specify the name of the provider.

**iidm.import.cgmes.post-processors**<br>
Optional property that defines all the CGMES post-processors which will be activated after import.
By default, it is an empty list.
One implementation of such a post-processor is available in PowSyBl in the [powsybl-diagram](https://github.com/powsybl/powsybl-diagram) repository, named [CgmesDLImportPostProcessor](./post_processor.md#cgmesdlimportpostprocessor).

**iidm.import.cgmes.powsybl-triplestore**<br>
Optional property that defines which Triplestore implementation is used. Currently, PowSyBl only supports [RDF4J](https://rdf4j.org/). `rdf4j` by default.

**iidm.import.cgmes.source-for-iidm-id**<br>
Optional property that defines if IIDM IDs must be obtained from the CGMES `mRID` (master resource identifier) or the CGMES `rdfID` (Resource Description Framework identifier). The default value is `mRID`.

**iidm.import.cgmes.store-cgmes-model-as-network-extension**<br>
Optional property that defines if the whole CGMES model is stored in the imported IIDM network as an [extension](import.md#cgmes-model) of the IIDM output network.
The default value is `false`.

The CGMES model triplestore is not closed after CGMES import when this option is enabled.
To reclaim memory, manually close the triplestore via the extension.

**iidm.import.cgmes.store-cgmes-conversion-context-as-network-extension**<br>
Optional property that defines if the CGMES conversion context is stored as an [extension](import.md#cgmes-conversion-context) of the IIDM output network.
It is useful for external validation of the mapping made between CGMES and IIDM.
Its default value is `false`.

The CGMES model triplestore is not closed after CGMES import when this option is enabled.
To reclaim memory, manually close the triplestore via the extension.

**iidm.import.cgmes.use-detailed-dc-model**<br>
Optional property that defines which IIDM DC model should be populated at import. Set to `true` to import DC objects into the detailed DC model, `false` to import into the reduced DC model. The default value is `false`.

**iidm.import.cgmes.import-node-breaker-as-bus-breaker**<br>
Optional property that forces CGMES model to be in topology bus/breaker in IIDM. This is a key feature when some models do not have all the breakers to connect and disconnect equipments in IIDM. In bus/breaker topology, connect and disconnect equipment only rely on terminal statuses and not on breakers. Its default value is `false`.

**iidm.import.cgmes.disconnect-boundary-line-if-boundary-side-is-disconnected**  
Optional property used at CGMES import that disconnects the IIDM boundary line if in the CGMES model the line is open at the boundary side. As IIDM does not have any equivalence for that, this is an approximation. Its default value is `false`.

**iidm.import.cgmes.missing-permanent-limit-percentage**<br>
Optional property used when in operational limits, temporary limits are present and the permanent limit is missing as it is forbidden in IIDM. The missing permanent limit is equal to a percentage of the lowest temporary limit, with the percentage defined by the value of this property if present, `100` by default.

**iidm.import.cgmes.cgm-with-subnetworks**<br>
Optional property to define if subnetworks must be added to the network when importing a Common Grid Model (CGM). Each subnetwork will model an Individual Grid Model (IGM). By default `true`: subnetworks are added, and the merging is done at IIDM level, with a main IIDM network representing the CGM and containing a set of subnetworks, one for each IGM. If the value is set to `false` all the CGMES data will be flattened in a single network and information about the ownership of each equipment will be lost.

**iidm.import.cgmes.cgm-with-subnetworks-defined-by**<br>
If `iidm.import.cgmes.cgm-with-subnetworks` is set to `true`, use this property to specify how the set of input files should be split by IGM: based on their filenames (use the value `FILENAME`) or by its modeling authority, read from the header (use the value `MODELING_AUTHORITY`).
Its default value is `MODELING_AUTHORITY`.

**iidm.import.cgmes.cgm-with-subnetworks-thread-count**<br>
If `iidm.import.cgmes.cgm-with-subnetworks` is set to `true`, use this property to define the number of threads used to import the IGMs of a CGM concurrently.
Its default value is `1`, meaning IGMs are imported sequentially.
If there are less IGMs than the number of configured threads, the importer will only use as many threads as there are IGMs.
The number of threads is also limited to the number of available logical processors minus one.

**iidm.import.cgmes.create-fictitious-voltage-level-for-every-node**<br>
Optional property that defines the fictitious voltage levels created by line container. If it is set to `true`, a fictitious voltage level is created for each connectivity node inside the line container.
If it is set to `false`, only one fictitious voltage level is created for each line container.
`true` by default.

**iidm.import.cgmes.use-previous-values-during-update**<br>
Optional property that defines whether the CGMES importer should use previous values to fill in missing SSH attributes during an update.
When EQ and one or more SSH files are imported separately, and this property is set to `true`, the importer will use values from previously imported SSH files to complete missing attributes in the SSH file currently being imported.
If set to `false`, missing SSH attributes will be filled using default values. 
This property does not apply to SV data. SV data is handled as a complete dataset, with no support for partial updates of the SV file.
`false` by default.

**iidm.import.cgmes.update-only-objects-in-files**<br>
Optional property that defines whether an update changes only the network elements of the CGMES objects in the files of the update.
An element is in the update if a CGMES object of the files has its id, one of its aliases, or a reference in one of its properties, its tap changers or its operational limits groups.
If set to `false`, the update changes all the network elements: the elements without an object in the files get their previous values or default values, as `iidm.import.cgmes.use-previous-values-during-update` defines.
If set to `true`, the state variables after the update are:
- Flows: the elements of the objects in the files get the flows, the solved tap positions and the solved section counts of the SV data of the files. Without SV data, they have no flows (`NaN`), no solved tap position and no solved section count. The other elements keep their flows, their solved tap positions and their solved section counts.
- Voltages and angles: the update sets them again for all the buses, from the SV data of the files. Without SV data, all the buses have no voltage and no angle (`NaN`). This is also true if set to `false`.
`false` by default.

**iidm.import.cgmes.remove-properties-and-aliases-after-import**<br>
Properties and aliases are generated during the EQ import process and are used both in the initial import and in subsequent network updates.
When this option is set to `true`, all generated properties and aliases are removed after the import/update process.
If the option is set to `true` during the initial import, then both the EQ and SSH files must be provided to obtain a valid network at the steady-state hypothesis level.
Cgmes importer will import the EQ file, create the properties and aliases, perform the update by importing the SSH file, and finally remove the properties and aliases.
If only the EQ file is provided, the properties and aliases will be deleted immediately after the import, not allowing any future update.<br>
In this case, the imported network will only be valid at the Equipment level.
If the option is set to `true` during an update, the update will be performed and then the properties and aliases will be removed.
Removing properties and aliases invalidates all subsequent updates but reduces the size of the IIDM network during serialization,
thereby improving performance. This option is suitable when the user does not need to preserve CGMES data for persistency purposes
or does not intend to perform further network updates.
`false` by default.

**iidm.import.cgmes.difference-conflict-behavior**<br>
Optional property that applies to `network.update` with a data source that contains a difference model file (`dm:DifferenceModel`).
The update refuses a data source with a difference model file and other CGMES files.
The property tells what to do with a conflict (a reverse value that is not the value of the network) or with a change that the import does not support.
The section [Difference model update](#cgmes-difference-model-update) gives the effect of `FAIL` and `IGNORE`, and the checks of the header.
`FAIL` by default.

**iidm.import.cgmes.silence-frequent-issues-warnings**  
Optional property that defines whether a warning log should be issued for the following issues that happen frequently on real cases:
- cim:OperationalLimit-s which could not be imported into IIDM:
  - cim:OperationalLimit-s of type CurrentLimit, ActivePowerLimit and ApparentPowerLimit can be imported in
    IIDM only if they relate to Branches (Lines, Tie-Lines, Two Windings Transformers), Three Windings Transformers,
    and Boundary Lines (at network side, limits at boundary side can not be imported).
  - For all other equipment types, no convertion is done. This is the case for example for Switches, Generators, Loads, etc...
- cim:Switch-es not imported because the import is Bus/Breaker and the switch from Bus and to Bus are the same Bus 
- missing minQ/maxQ for cim:EquivalentInjection-s and cim:SynchronousMachine-s 

If the option is set to `false`, a warning is logged for every occurrence of the above issues, which may lead to excessive logging in real cases.  
If the option is set to `true`, no warning is logged for any of the above issues.  
 
`false` by default.
