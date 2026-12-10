# Export

The export of an IIDM grid model to a UCTE-DEF file is a direct conversion: every supported network element is converted
into its UCTE-DEF equivalent. Further information about the format can be found in the UCTE-DEF
[format specification](format_specification.md).

## Limitations

**Supported equipments**: The export fails with a `UcteException` if the network contains any of the following elements,
which have no UCTE-DEF equivalent: shunt compensators, static VAR compensators, batteries, LCC or VSC converter
stations, HVDC lines, or three-winding transformers.

**Follows UCTE-DEF import**: Export is possible if the file was imported with the same format. For instance, if you
import a UCTE-DEF file in PowSyBl, you can update some elements and then export it back to UCTE-DEF format. However,
exporting to UCTE-DEF format a file imported from another format most often leads at best to incorrect file content, at
worst to an exporter failure. Some examples are listed here after.

**Transformers Tap Changers**: UCTE-DEF describes a tap changer with a constant-step model: the taps are numbered from
`-n` to `+n` around a neutral tap at position `0`, and the voltage (or angle) step between two consecutive taps is
constant. IIDM tap changers have no such constraints: low and high positions can be any integer and each one is
associated to a free value. On export, the taps are renumbered around the neutral tap (see
[Tap numbering](#tap-numbering)), but tap steps that don't follow a constant-step model can't be represented exactly.
In that case, the export does not fail, but the tap changer is approximated and a warning is [reported](#reporting)
(see [Deviation from the constant-step model](#deviation-from-the-constant-step-model)).
A tap changer with a single step can't be described by this model: it is not exported, and a warning is
[reported](#reporting) (see [Tap numbering](#tap-numbering)).

**Substation countries with the `Counter` naming strategy**: the `Counter` naming strategy builds node codes from the
countries of the substations. With it, the export fails with a `UcteException` if a substation has no country, or a
country not supported by UCTE-DEF (see section 1.3, "UCTE country codes", of the
[UCTE-DEF specification](https://eepublicdownloads.entsoe.eu/clean-documents/pre2015/publications/ce/otherreports/UCTE-format.pdf#page=6)).
The `Default` naming strategy reads node codes from bus ids and does no such check.

## Options

These properties can be defined in the configuration file in
the [import-export-parameters-default-value](../../user/configuration/import-export-parameters-default-value.md#import-export-parameters-default-value)
module.

**ucte.export.naming-strategy**<br>
The `ucte.export.naming-strategy` property is an optional property that defines the naming strategy to be used for UCTE
export.

Default naming strategy (`Default`) expects the network elements' ID to be totally compatible with UCTE-DEF norm (e.g.,
a network initially imported from a UCTE-DEF file), and throws an exception if any network element does not respect the
norm. It does not do any ID modification.

**ucte.export.combine-phase-angle-regulation**<br>
The `ucte.export.combine-phase-angle-regulation` property is an optional property that defines, for a two-winding
transformer that has both a ratio and a phase tap changer, whether the ratio tap changer's current step should be folded
into the exported angle regulation δu. This only applies to `ASYM` angle regulations. See
[angle regulation](#angle-regulation) below.

Its default value is `false`.

**ucte.export.post-processors**<br>
The `ucte.export.post-processors` property is an optional property that defines the list of post-processors to apply,
in the given order, after the conversion of the network and before the writing of the UCTE-DEF file.

[![Javadoc](https://img.shields.io/badge/-javadoc-blue.svg)](https://javadoc.io/doc/com.powsybl/powsybl-core/latest/com/powsybl/ucte/converter/UcteExportPostProcessor.html)
Post-processors are implementations of `UcteExportPostProcessor`.

Post-processors can:

- Modify the converted UCTE network.
  Comments can be added to the first comment block, or to additional comment blocks written in front of the `##N`,
  `##L`, `##T` and `##R` blocks.
- define the order of the nodes inside each `##Z` block.

**Post-processors configuration**: Post-processors are applied in the given input order, first for all modifications.
Once all the post-processors have modified the UCTE network, the UCTE node comparators of the post-processors are
requested. They are only used to compare nodes of the same country (the same `##Z` block), and are chained in the given
order, each one only breaking the ties of the previous ones. The default natural order is always used as a final
tie-break.

By default, the post-processors are an empty list.

**Built-in post-processors**

- `deenergized-branches-out-of-operation`: exports out of operation the elements left without voltage in the load flow
  results, see [Line status](#line-status).

## From IIDM to UCTE

### Node conversion

Every bus of the network's [bus/breaker view](../../grid_model/network_subnetwork.md#voltage-level) is converted into a
UCTE node, using the naming strategy to compute its UCTE node code. If several loads or generators are connected to the
bus, their injections are aggregated
(see [Aggregation of several generators and loads](#aggregation-of-several-generators-and-loads)).

The table below maps every UCTE-DEF node attribute to its source in IIDM. Unless stated otherwise, an attribute with no
IIDM source is left undefined in the exported node.

| UCTE-DEF attribute                                   | Source in IIDM                                                                                   | Computation                                                                                                                                                                                                                                               |
|------------------------------------------------------|--------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Node code                                            | Bus                                                                                              | Computed by the [naming strategy](#options).                                                                                                                                                                                                              |
| Geographical name                                    | Bus `geographicalName` property                                                                  | Used as-is.                                                                                                                                                                                                                                               |
| Node status                                          | Bus fictitiousness                                                                               | `0` (real node) if the bus is not fictitious, `1` (equivalent node) otherwise, following the [UCTE-DEF specification](https://eepublicdownloads.entsoe.eu/clean-documents/pre2015/publications/ce/otherreports/UCTE-format.pdf)'s node status convention. |
| Node type                                            | Connected generators' voltage regulation; whether the bus is the network's slack bus             | Derived from the connected generators' voltage regulation and whether the bus is the network's slack bus. Further information in [Node type](#node-type).                                                                                                 |
| Voltage reference (kV)                               | Connected generators' target voltage                                                             | Selected among the generators' targets; left undefined if there is no usable target. See [Voltage reference selection](#voltage-reference-selection).                                                                                                     |
| Active load (MW)                                     | Connected loads' `P0`                                                                            | Sum of the `P0` of the connected loads; `0` if there is no load.                                                                                                                                                                                          |
| Reactive load (MVar)                                 | Connected loads' `Q0`                                                                            | Sum of the `Q0` of the connected loads; `0` if there is no load.                                                                                                                                                                                          |
| Active power generation (MW)                         | Connected generators' target active power (`targetP`)                                            | Opposite of the sum of the `targetP` of the connected generators (UCTE-DEF convention: generation is negative); undefined values are ignored; `0` if there is no generator.                                                                               |
| Reactive power generation (MVar)                     | Connected generators' target reactive power                                                      | Opposite of the sum of the target reactive power of the connected generators; undefined values are ignored; `0` if there is no generator.                                                                                                                 |
| Minimum permissible active power generation (MW)     | Connected generators' `minP`                                                                     | Opposite of the sum of the `minP`; left undefined if the limit is out of bounds. See [Active and reactive power generation limits](#active-and-reactive-power-generation-limits).                                                                         |
| Maximum permissible active power generation (MW)     | Connected generators' `maxP`                                                                     | Opposite of the sum of the `maxP`; left undefined if the limit is out of bounds. See [Active and reactive power generation limits](#active-and-reactive-power-generation-limits).                                                                         |
| Minimum permissible reactive power generation (MVar) | Connected generators' reactive limits, each evaluated at the generator's own target active power | Opposite of the sum of the minimum reactive limits; left undefined if the limit is out of bounds. See [Active and reactive power generation limits](#active-and-reactive-power-generation-limits).                                                        |
| Maximum permissible reactive power generation (MVar) | Connected generators' reactive limits, each evaluated at the generator's own target active power | Opposite of the sum of the maximum reactive limits; left undefined if the limit is out of bounds. See [Active and reactive power generation limits](#active-and-reactive-power-generation-limits).                                                        |
| Static of primary control (%)                        | *(none)*                                                                                         | Always left undefined.                                                                                                                                                                                                                                    |
| Nominal power for primary control (MW)               | *(none)*                                                                                         | Always left undefined.                                                                                                                                                                                                                                    |
| Three-phase short-circuit power (MVA)                | *(none)*                                                                                         | Always left undefined.                                                                                                                                                                                                                                    |
| X/R ratio                                            | *(none)*                                                                                         | Always left undefined.                                                                                                                                                                                                                                    |
| Power plant type                                     | Connected generators' `powerPlantType` property, or their energy source                          | Derived from the generators' `powerPlantType` property or energy source; `F` if they differ. Further information in [Power plant type](#power-plant-type).                                                                                                |

#### Node type

The node type is `0` (PQ node) by default. It is set to `2` (PU node) if the bus has at least one connected,
voltage-regulating generator and a voltage reference is found (see
[Voltage reference selection](#voltage-reference-selection)). It is set to `3` (global slack node) if the bus is the
network's [slack bus](../../grid_model/extensions.md#slack-terminal), which takes precedence over the PU case. `1` (Q and
θ constant) is never produced by the export. See the
[UCTE-DEF specification](https://eepublicdownloads.entsoe.eu/clean-documents/pre2015/publications/ce/otherreports/UCTE-format.pdf)
for the full node type convention.

#### Power plant type

The `powerPlantType` property of each connected generator (typically set at import time) is used if present; otherwise,
the energy source of the generator is converted to a UCTE power plant type according to the following table:

| IIDM Energy source | UCTE Power plant type |
|:------------------:|:---------------------:|
|       Hydro        |      `H` (hydro)      |
|      Nuclear       |     `N` (nuclear)     |
|      Thermal       |      `C` (Coal)       |
|        Wind        |      `W` (Wind)       |
|   Other sources    |     `F` (further)     |

If the generators of a bus do not all have the same power plant type, type `F` is used.

See the convention for power plant types in
[UCTE-DEF specification](https://eepublicdownloads.entsoe.eu/clean-documents/pre2015/publications/ce/otherreports/UCTE-format.pdf):

#### Aggregation of several generators and loads

Several loads or generators can be connected to the same bus. They are exported as a single UCTE-DEF node, with the
rules described in [Node conversion](#node-conversion): loads, active and reactive generation are summed, the limits are
aggregated as described in [Active and reactive power generation limits](#active-and-reactive-power-generation-limits),
the power plant type is `F` if the generators' types differ, and the node is a PU node if at least one generator
regulates voltage and a voltage reference is selected.

#### Active and reactive power generation limits

In a UCTE-DEF file, the minimum and maximum permissible generation of a node can be left empty, meaning that the limit
is not defined. When such a file is imported, PowSyBl sets the missing limits to `-9999` (minimum) and `9999`
(maximum). CGMES conversion implements a similar behavior, using a very large value to signify "no limit" (actually, the
largest encodable: `Double.MAX_VALUE`).

On export, a limit is left empty if it is outside of bounds `-9999` and `9999` (included):

- a minimum limit lower than or equal to `-9999` is left undefined,
- a maximum limit greater than or equal to `9999` is left undefined.

If a bus has several generators, each of the four limits (`minP`, `maxP`, minimum and maximum reactive limits) is
aggregated independently. The reactive limits of each generator are evaluated at its own target active power.

- If the limit of any generator is out of bounds ("no limit"), the aggregated limit is left undefined. This is checked
  before summing: a `9999` value never takes part in a sum.
- Otherwise, the aggregated limit is the sum of the generators' limits. If this sum is itself out of bounds, the limit
  is left undefined and a warning is reported.

##### Voltage reference selection

A UCTE-DEF node has a single voltage reference. When several generators are connected to a bus, the target voltage of
one of them has to be selected for the exported node. Each generator provides at most one candidate target voltage, then
one candidate is kept.

A voltage-regulating generator provides:

- its local target voltage (`localTargetV`), if defined (case *local*);
- otherwise, the target value of its voltage regulation, if defined:
  - used as-is if its regulating terminal is on the exported bus (case *local*),
  - ignored if its regulating terminal is disconnected: the generator provides no candidate, and a warning is
    [reported](#reporting),
  - rescaled if its regulating terminal is on another bus (case *remote*):

$$
V_{ref} = V_{target} \times \dfrac{V_{nom,local}}{V_{nom,remote}}
$$

where $V_{target}$ is the target value of the generator's voltage regulation (in kV, at the regulated bus),
$V_{nom,local}$ the nominal voltage of the exported bus and $V_{nom,remote}$ the nominal voltage of the regulated bus.
This keeps the per-unit target, and is an approximation which ignores transformer ratios and voltage drops. A warning is
[reported](#reporting) if the selected candidate is rescaled.

A generator that does not regulate voltage provides its local target voltage, if defined (case *non-regulating*). This
keeps the voltage reference of a PQ node imported from a UCTE-DEF file.

The candidates of the first non-empty case are considered, in this order: local, remote, non-regulating. Among them,
the one of the generator with the largest target active power is kept (ties are broken by the smallest generator id). A
warning is reported if the candidates have different values. A warning is also reported if the kept candidate comes
from a non-regulating generator while another generator of the bus regulates voltage: the node is then exported as a PU
node whose voltage reference is not a regulation target. If there is no candidate, the voltage reference is left
undefined and the node is exported as a PQ node; if a generator of the bus regulates voltage, a warning is reported.

### Line conversion

Every [switch](../../grid_model/network_subnetwork.md#breakerswitch) (as a busbar coupler), [line](../../grid_model/network_subnetwork.md#line),
unpaired [boundary line](../../grid_model/network_subnetwork.md#boundary-line), and [tie line](../../grid_model/network_subnetwork.md#tie-line)
of the network is converted into one or more UCTE lines, using the naming strategy to compute each line's node codes and
order code. A boundary line or a tie line additionally creates an [X-node](#x-nodes).

The table below maps every UCTE-DEF line attribute to its source in IIDM. Unless stated otherwise, an attribute with no
IIDM source is left undefined in the exported line.

| UCTE-DEF attribute               | Source in IIDM                                                                                                         | Computation                                                                                                                         |
|----------------------------------|------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------|
| Node codes (1, 2) and order code | Id of the switch, line, or boundary line (each side's boundary line id, for a tie line)                                | Computed by the [naming strategy](#options) from the element's id.                                                                  |
| Status                           | Switch open/closed state; branch/boundary line fictitiousness and connection state; boundary line `isCoupler` property | See [Line status](#line-status) below.                                                                                              |
| Resistance R (Ω)                 | Line's/boundary line's `r`                                                                                             | Used as-is; `0` for a busbar coupler (switch).                                                                                      |
| Reactance X (Ω)                  | Line's/boundary line's `x`                                                                                             | Used as-is; `0` for a busbar coupler (switch).                                                                                      |
| Susceptance B (μS)               | Line's `b1`/`b2`; boundary line's `b`                                                                                  | `0` for a busbar coupler (switch); sum of `b1` and `b2` for a line; the boundary line's `b` for a boundary line or a tie line side. |
| Current limit I (A)              | Switch's `currentLimit` property; line's/transformer's/boundary line's permanent current limit(s)                      | See [Current limit](#current-limit) below.                                                                                          |
| Element name                     | `elementName` property                                                                                                 | Used as-is; left undefined if the property is absent.                                                                               |

#### Line status

The status follows the
[UCTE-DEF specification](https://eepublicdownloads.entsoe.eu/clean-documents/pre2015/publications/ce/otherreports/UCTE-format.pdf)'s
convention for element status:
- `0`: real element in operation
- `8`: real element out of operation
- `1`: equivalent element in operation
- `9`: equivalent element out of operation
- `2`: busbar coupler in operation
- `7`: busbar coupler out of operation

It is derived as follows:
- **Switch**: `2` if closed, `7` if open.
- **Line**, **two-winding transformer**, and each side of a **tie line**: `0`/`8` (real) if not fictitious, `1`/`9`
  (equivalent) if fictitious; the `_IN_OPERATION` variant if the branch's two terminals (or the tie line side's single
  terminal) are connected, the `_OUT_OF_OPERATION` variant otherwise.
- **Boundary line**: if its `isCoupler` property is `true`, it is exported as a busbar coupler, `2` if its terminal is
  connected, `7` otherwise; if not, it follows the same real/equivalent convention as a line, based on its
  fictitiousness and terminal connection state.

When the `deenergized-branches-out-of-operation` [post-processor](#options) is enabled, the statuses derived above are
corrected using the load flow results of the network, that is the voltages of its buses (bus view). The network may or
may not contain such results.

When the network has load flow results:
- an element in operation is exported out of operation (`0` to `8`, `1` to `9`, `2` to `7`) if one of its connected
  terminals is on a bus without voltage;
- a closed switch is exported out of operation (`2` to `7`) if its buses have no voltage;
- all the other elements keep the status derived above.

The network is considered to have no load flow results if no bus of its main connected component has a voltage. In
that case, no status is changed and a warning is reported. Only the main connected component is checked because it is
the one a load flow always computes. As a consequence, islands left out of the load flow (for example when only the
main connected component is computed) have no voltage, and their elements are exported out of operation.

#### Current limit

- **Switch**: taken from the `currentLimit` property if it can be parsed as an integer; otherwise left undefined, and a
  warning is [reported](#reporting).
- **Line** and **two-winding transformer**: if a permanent current limit is defined on both sides, the smaller of the
  two is used; otherwise, the one that is defined is used, if any; left undefined if neither side has one.
- **Boundary line** (and each side of a tie line): the boundary line's own permanent current limit, if defined; left
  undefined otherwise.

#### X-nodes

An unpaired boundary line is converted into an X-node and a UCTE line connecting it to the corresponding real node. A
tie line is converted into an X-node and two UCTE lines, one for each side, using the same rules as for a standalone
boundary line.

The X-node is a UCTE node; the table below maps every UCTE-DEF node attribute to its source for an X-node, following
the same conventions as [node conversion](#node-conversion) above.

| UCTE-DEF attribute                                     | Source in IIDM                                                            | Computation                                                                                                                                                                                                                    |
|--------------------------------------------------------|---------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Node code                                              | Boundary line's pairing key, or id if it has none (tie line: pairing key) | Computed by the [naming strategy](#options).                                                                                                                                                                                   |
| Geographical name                                      | Boundary line's `geographicalName` property                               | Used as-is; for a tie line, merged from both boundary lines, see [Tie line properties](#tie-line-properties).                                                                                                                  |
| Node status                                            | Boundary line's `status_XNode` property                                   | `EQUIVALENT` if set to `EQUIVALENT`, `REAL` otherwise; for a tie line, merged from both boundary lines, see [Tie line properties](#tie-line-properties).                                                                       |
| Node type                                              | Unpaired boundary line's generation part voltage regulation               | `PU` if the generation part regulates voltage, `PQ` otherwise; always `PQ` for a tie line's X-node or if the boundary line has no generation part (see [Boundary line without generation](#boundary-line-without-generation)). |
| Voltage reference (kV)                                 | Unpaired boundary line's generation part target voltage                   | Used as-is, only if the generation part regulates voltage; left undefined otherwise (including with [no generation](#boundary-line-without-generation) part), and always for a tie line's X-node.                              |
| Active load (MW)                                       | Unpaired boundary line's `P0`                                             | Used as-is; `0` for a tie line's X-node.                                                                                                                                                                                       |
| Reactive load (MVar)                                   | Unpaired boundary line's `Q0`                                             | Used as-is; `0` for a tie line's X-node.                                                                                                                                                                                       |
| Active power generation (MW)                           | Unpaired boundary line's generation part target active power              | Opposite sign; `0` if undefined, for a tie line's X-node or if the boundary line has no generation part (see [Boundary line without generation](#boundary-line-without-generation)).                                           |
| Reactive power generation (MVar)                       | Unpaired boundary line's generation part target reactive power            | Opposite sign; `0` if undefined, for a tie line's X-node or if the boundary line has no generation part (see [Boundary line without generation](#boundary-line-without-generation)).                                           |
| Min./max. permissible active/reactive power generation | Unpaired boundary line's generation part min/max limits                   | Same rules as for a node, see [Active and reactive power generation limits](#active-and-reactive-power-generation-limits); only set if the generation part regulates voltage; always undefined for a tie line's X-node.        |
| Static of primary control (%)                          | *(none)*                                                                  | Always undefined.                                                                                                                                                                                                              |
| Nominal power for primary control (MW)                 | *(none)*                                                                  | Always undefined.                                                                                                                                                                                                              |
| Three-phase short-circuit power (MVA)                  | *(none)*                                                                  | Always undefined.                                                                                                                                                                                                              |
| X/R ratio                                              | *(none)*                                                                  | Always undefined.                                                                                                                                                                                                              |
| Power plant type                                       | *(none)*                                                                  | Always undefined.                                                                                                                                                                                                              |

##### Boundary line without generation

If the original boundary line has no generation part, its X-node is exported as a `PQ` node without generation:

- the voltage reference is left undefined
- the permissible generation limits are left undefined
- the active and reactive power generations are set to `0`

#### Tie line properties

A tie line originates from 2 boundary lines. _Geographical name_ and _element name_ are values carried in IIDM by
custom properties (further information on how they are sourced in [UCTE import](./import.md#line-conversion)). Although
we expect both sides of the line to carry the same value for the same property, there can be discrepancies.

- If both boundary lines have the same value, it is used in the exported tie line.
- If one of the boundary lines has an empty value, the other boundary line's value is used.
- If both boundary lines have different values, the exported tie line field remains empty.

### Two-winding transformer conversion

Every [two-winding transformer](../../grid_model/network_subnetwork.md#two-winding-transformer) of the network is
converted into a UCTE transformer.

The table below maps every UCTE-DEF transformer attribute to its source in IIDM.

| UCTE-DEF attribute                          | Source in IIDM                                      | Computation                                                                                            |
|---------------------------------------------|-----------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| Node codes (1, 2) and order code            | Transformer id                                      | Computed by the [naming strategy](#options) from the transformer's id.                                 |
| Status                                      | Transformer fictitiousness and connection state     | See [Line status](#line-status).                                                                       |
| Resistance R (Ω)                            | Transformer's `r`                                   | Used as-is.                                                                                            |
| Reactance X (Ω)                             | Transformer's `x`                                   | Used as-is.                                                                                            |
| Susceptance B (μS)                          | Transformer's `b`                                   | Used as-is.                                                                                            |
| Current limit I (A)                         | Transformer's permanent current limits (both sides) | See [Current limit](#current-limit).                                                                   |
| Element name                                | `elementName` property                              | Used as-is; left undefined if the property is absent.                                                  |
| Rated voltage 1 (kV, non-regulated winding) | Transformer's `ratedU2`                             | Used as-is; swapped with rated voltage 2, see [Rated voltages](#rated-voltages).                       |
| Rated voltage 2 (kV, regulated winding)     | Transformer's `ratedU1`                             | Used as-is; swapped with rated voltage 1, see [Rated voltages](#rated-voltages).                       |
| Nominal power (MVA)                         | Transformer's `ratedS`                              | See [Nominal power](#nominal-power).                                                                   |
| Conductance G (μS)                          | Transformer's `g`                                   | Used as-is.                                                                                            |

#### Rated voltages

Because UCTE-DEF has the regulated winding on side 2, while IIDM has it on side 1, the rated voltages are swapped on
export: the UCTE transformer's rated voltage 1 (non-regulated winding) is the transformer's `ratedU2`, and its rated
voltage 2 (regulated winding) is its `ratedU1`.

If the transformer has a ratio and/or a phase tap changer, a regulation is exported.

#### Nominal power

The nominal power is the transformer's rated apparent power `ratedS`, used as-is.
Being truncated to the 5 characters of the field, the `1e-5` MVA value set by the UCTE-DEF import for a zero
nominal power is written back as `0.000`.<br>
If `ratedS` is undefined (`Double.NaN`), the value of the `nomimalPower` property is used instead:
the `nomimalPower` property was set by the UCTE-DEF import in older PowSyBl versions (with a typo),
and this is to remain retro-compatible with networks serialized with these older versions.

If both `ratedS` is `NaN` and legacy property `nomimalPower` is absent or null, `99999` MVA is written in the file, and
a warning is [reported](#reporting). This value is chosen because it cannot be mistaken for the nominal power of a real
transformer (too large).

#### Phase regulation

If the transformer has a [ratio tap changer](../../grid_model/additional.md#ratio-tap-changer), it is converted into a
phase regulation.

The table below maps every UCTE-DEF phase regulation attribute to its source in IIDM.

| UCTE-DEF attribute       | Source in IIDM                                 | Computation                                                                                                                       |
|--------------------------|------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| δu (%)                   | Ratio tap changer's tap steps' ρ               | Computed from the ρ of the two extreme taps, see formula in [δu formula](#δu-formula).                                            |
| n (number of taps)       | Ratio tap changer's tap positions              | Distance between the neutral tap and the furthest end of the tap range, see [Tap numbering](#tap-numbering).                      |
| n' (tap position)        | Ratio tap changer's current tap position       | Current tap position, counted from the neutral tap, see [Tap numbering](#tap-numbering).                                          |
| Voltage set point U (kV) | Ratio tap changer's target voltage (`targetV`) | Used as-is; left undefined if the ratio tap changer has no target voltage.                                                        |

##### δu formula
$$
\delta u = 100 \times \left (\dfrac{1}{\rho_{max}} - \dfrac{1}{\rho_{min}}\right) / (N - 1)
$$

where $N$ is the number of steps of the IIDM tap changer, $\rho_{min}$ the ρ of the lowest tap position and $\rho_{max}$
the ρ of the highest tap position. Note that $N$ and the exported n can differ, see [Tap numbering](#tap-numbering).

#### Angle regulation

If the transformer has a [phase tap changer](../../grid_model/additional.md#phase-tap-changer), it is converted into an
angle regulation.

The table below maps every UCTE-DEF angle regulation attribute to its source in IIDM.

| UCTE-DEF attribute      | Source in IIDM                            | Computation                                                                                                                                  |
|-------------------------|-------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------|
| Regulation type         | Phase tap changer's tap steps' ρ and α    | `SYMM` if the ρ of every tap is `1` and some α is not `0°`, `ASYM` otherwise (a δu of `0` is exported as `ASYM`).                            |
| δu (%)                  | Phase tap changer's tap steps' α and/or ρ | See the formulas in [SYMM regulation δu formula](#symm-regulation-δu-formula) and [ASYM regulation δu formula](#asym-regulation-δu-formula). |
| Angle θ (°)             | Phase tap changer's tap steps' α and/or ρ | Fixed at `90°` for a `SYMM` regulation; see the [ASYM regulation δu formula](#asym-regulation-δu-formula) otherwise.                         |
| n (number of taps)      | Phase tap changer's tap positions         | Distance between the neutral tap and the furthest end of the tap range, see [Tap numbering](#tap-numbering).                                 |
| n' (tap position)       | Phase tap changer's current tap position  | Current tap position, counted from the neutral tap, see [Tap numbering](#tap-numbering).                                                     |
| Regulation power P (MW) | Phase tap changer's `regulationValue`     | Opposite of `regulationValue`.                                                                                                               |

##### SYMM regulation δu formula
For a `SYMM` regulation, the angle is fixed at `90°` and the δu (%) is computed from the α of the two extreme taps:

$$
\delta u = 100 \times 2 \times \left (\tan\left (\dfrac{\alpha_{max}}{2}\right) - \tan\left (\dfrac{\alpha_{min}}{2}\right)\right) / (N - 1)
$$

where $N$ is the number of steps of the IIDM tap changer, $\alpha_{min}$ the α of the lowest tap position and
$\alpha_{max}$ the α of the highest tap position.

##### ASYM regulation δu formula

For an `ASYM` regulation, the δu (%) and the angle are computed from the distance, in the complex plane, between the
points $\frac{1}{\rho} e^{-i\alpha}$ of the two extreme taps: the δu (%) is $100$ times this distance divided by
$N - 1$, and the angle θ is the direction of the line joining these two points. If the [
`ucte.export.combine-phase-angle-regulation`](#options)
option is enabled and the transformer also has a ratio tap changer, the computed δu (%) is divided by the ρ of the ratio
tap changer's current step.
When the δu (%) is `0`, the angle is undefined and is exported as `90°`.

**Note:** the sign of α is inverted in both cases, because the phase tap changer is on side 2 in the
[UCTE-DEF specification](https://eepublicdownloads.entsoe.eu/clean-documents/pre2015/publications/ce/otherreports/UCTE-format.pdf),
and on side 1 in IIDM.

#### Tap numbering

In UCTE-DEF, the taps of a regulation are numbered from -n to +n, the neutral tap being at position `0`. The UCTE-DEF
specification calls n the "number of taps": it is the number of taps on each side of the neutral tap, so a regulation
has 2n + 1 taps in total. In IIDM, the tap positions range from a low to a high tap position, and the neutral tap can be
anywhere in this range. The taps of each tap changer (ratio and phase, independently) are therefore renumbered on
export:

1. The neutral tap is found:
   - for a ratio tap changer, it is the tap whose ρ is equal to `1`, or, if there is none, the tap whose ρ is the
     closest to `1`;
   - for a phase tap changer, it is the tap whose ρ is equal to `1` and α is equal to `0°`, or, if there is none, the
     tap whose α is the closest to `0°`.

   If several taps are equally close (including several taps that are exactly neutral, as with a δu of `0`), the one
   closest to the middle of the tap range is chosen.
2. All the tap positions are shifted, so that the neutral tap is at position `0`.
3. The number of taps n is the distance between the neutral tap and the furthest end of the tap range, so that the range
   from -n to +n covers all the IIDM taps.
4. The tap position n' is the shifted current tap position.

> ##### Examples
> A ratio tap changer with taps from `1` to `21`:
> - A neutral tap at position `11` and a current tap at position `14` is exported with n = `10` and n' = `3`.
> - A neutral tap at position `8` and a current tap at position `14` would be exported with n = `13` (the distance
    between positions `8` and `21`) and n' = `6`.

When the tap range is not centered on the neutral tap, as in the second case, the UCTE-DEF range is larger than the
IIDM one on the shorter side, and a warning is [reported](#reporting). This does not change the exported δu, nor the
current tap position.

A tap changer with a single step would be exported with n = `0`, which a UCTE-DEF reader treats as an incomplete
regulation. Such a tap changer is therefore not exported, and a warning is [reported](#reporting).

#### Deviation from the constant-step model

A UCTE-DEF regulation is a constant-step model: δu (and the angle θ, for an angle regulation) is computed from the two
extreme taps only, determining the ρ and α of every tap. Since the IIDM tap changers don't have this constraint (any
value is possible at each tap position), the taps values can differ between the original tap changer and the exported
UCTE-DEF tap changer.

After converting a tap changer, the export compares each IIDM tap step with the value implied by the exported
regulation. If at least one of them differs by more than $10^{-6}$, one warning is [reported](#reporting) for this tap
changer. Since δu (%) is rounded to 4 decimals, this tolerance is increased by the effect of the rounding on each tap,
so that the rounding alone doesn't raise a warning. The exported values are not modified. For an `ASYM` regulation with the
[`ucte.export.combine-phase-angle-regulation`](#options) option enabled, the comparison uses the δu (%) before its
division by the ratio tap changer's ρ.

### Voltage levels without substation

Voltage levels that belong to no substation (for instance those created by the CGMES importer for the junction of a
T-line, or between line segments in series) are exported like any other voltage level.

The `Counter` naming strategy needs their country, and computes it without modifying the network:

- if the network holds a single country, every voltage level without substation gets it;
- otherwise, the voltage levels are grouped by connected components, considering lines only (whatever their status;
  tie lines and boundary lines are not considered), and a voltage level without substation gets the country of the
  substations of its component. The export fails with a `UcteException` if the component holds substations of several
  countries: in the European grid, cross-border connections are tie lines;
- a component holding no substation is isolated. The export fails with a `UcteException` if one of its voltage levels
  holds equipment (busbar sections aside). Otherwise, its voltage levels are not exported and a warning is reported.

## Reporting

When a [ReportNode](../../user/functional_logs/index.md) is provided to the export, one report node is created per
conversion step (voltage levels, buses and switches, boundary lines, lines, tie lines, transformers) and per exported
file. The following situations are reported:

| Situation                                                                                                    | Severity | See                                                                                         |
|--------------------------------------------------------------------------------------------------------------|----------|---------------------------------------------------------------------------------------------|
| A switch has no usable `currentLimit` property                                                               | `WARN`   | [Current limit](#current-limit)                                                             |
| A two-winding transformer has no usable nominal power                                                        | `WARN`   | [Nominal power](#nominal-power)                                                             |
| A node regulates voltage but none of its generators provides a voltage target: it is exported as PQ          | `WARN`   | [Voltage reference selection](#voltage-reference-selection)                                 |
| A node regulates voltage but its voltage target comes from a non-regulating generator                        | `WARN`   | [Voltage reference selection](#voltage-reference-selection)                                 |
| The generators of a bus have different candidate voltage targets; the kept value and its generator are given | `WARN`   | [Voltage reference selection](#voltage-reference-selection)                                 |
| The kept voltage target is rescaled from a remote bus with a different nominal voltage                       | `WARN`   | [Voltage reference selection](#voltage-reference-selection)                                 |
| A generator regulates the voltage of a disconnected terminal; its voltage target is ignored                  | `WARN`   | [Voltage reference selection](#voltage-reference-selection)                                 |
| The sum of finite generator power limits reaches or exceeds `9999` in absolute value                         | `WARN`   | [Active and reactive power generation limits](#active-and-reactive-power-generation-limits) |
| With the `Counter` naming strategy, a voltage level has no substation and no equipment                       | `WARN`   | [Voltage levels without substation](#voltage-levels-without-substation)                     |
| The generators of a bus have different power plant types                                                     | `INFO`   | [Power plant type](#power-plant-type)                                                       |
| The tap range of a tap changer is not centered on its neutral tap                                            | `WARN`   | [Tap numbering](#tap-numbering)                                                             |
| A tap changer has a single step: it is not exported                                                          | `WARN`   | [Tap numbering](#tap-numbering)                                                             |
| The tap steps of a ratio or phase tap changer differ from the exported constant-step model                   | `WARN`   | [Deviation from the constant-step model](#deviation-from-the-constant-step-model)           |

**Post-processors**<br>
One report node is also created per applied post-processor. The `deenergized-branches-out-of-operation` post-processor
reports, under its node:

- with a `WARN` severity, that the main connected component has no load flow results,
- with an `INFO` severity, the number of de-energized elements exported out of operation, detailed per element (type
  and UCTE id).
