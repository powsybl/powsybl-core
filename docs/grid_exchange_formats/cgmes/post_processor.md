# CGMES post-processors

## CgmesDLImportPostProcessor
This post-processor loads the diagram layout (DL) profile contained in the CGMES file, if available, into the triplestore.
The diagram layout profile contains the data which is necessary to represent a drawing of the diagram corresponding to the CGMES file.
For instance, it contains the position of all equipment.

This post-processor is enabled by adding the name `cgmesDLImport` to the list associated to `iidm.import.cgmes.post-processors` property.

## CgmesGLImportPostProcessor
<span style="color: red">TODO</span>

## CgmesMeasurementsPostProcessor
This post-processor attaches the measurements of the CGMES model to the equipment of the network, as
[measurements](../../grid_model/extensions.md#measurements) and
[discrete measurements](../../grid_model/extensions.md#discrete-measurements) extensions.

This post-processor is enabled by adding the name `measurements` to the list associated to `iidm.import.cgmes.post-processors` property.

An `Analog` that is attached to a connectable is imported as a measurement of that connectable. The type of the measurement
is derived from `Measurement.measurementType`:

| CGMES measurement type                           | IIDM measurement type |
|--------------------------------------------------|-----------------------|
| `ActivePower`, `ThreePhaseActivePower`           | `ACTIVE_POWER`        |
| `ReactivePower`, `ThreePhaseReactivePower`       | `REACTIVE_POWER`      |
| `ApparentPower`                                  | `APPARENT_POWER`      |
| `Voltage`, `PhaseVoltage`                        | `VOLTAGE`             |
| `Current`                                        | `CURRENT`             |
| `Angle`                                          | `ANGLE`               |
| `Frequency`                                      | `FREQUENCY`           |

Any other CGMES type is imported as `OTHER`, unless the `iidm.import.cgmes.analog-types-mapping` property maps it to an
IIDM type. The CGMES type is kept in the `cgmesType` property of the measurement.

No measurement is created for an `Analog` that is attached to another element, for example a bay. The identifier of the
`Analog` is then stored in a property of that element, or of the voltage level of the bay.

Each `Discrete` is imported as a discrete measurement, without its value.

The `iidm.import.cgmes.*` properties named in this section are read from the
[import-export-parameters-default-value](../../user/configuration/import-export-parameters-default-value.md) module of
the platform configuration.

### Measurement values

The value of a measurement is read from the `AnalogValue` of its `Analog`.

An `Analog` can have several values, one for each `MeasurementValueSource`, for example a telemetered value and an estimated
value. The `iidm.import.cgmes.measurement-value-source` property gives the name of the source to read. When the property is
not set, a value is read only if it is the only value of its `Analog`. When no value is read, the measurement has no value
and is not valid.

The value is multiplied by the factor of `Measurement.unitMultiplier`, for example 1000 for `k`. It is then converted from
the unit of `Measurement.unitSymbol` to the unit that IIDM uses for the same quantity:

| CGMES unit symbol  | Unit of the measurement value |
|--------------------|-------------------------------|
| `W`                | MW                            |
| `VAr`              | MVar                          |
| `VA`               | MVA                           |
| `V`                | kV                            |
| `rad`              | degrees                       |
| any other, or none | unchanged                     |

The measurement uses the sign convention of an IIDM terminal: an active or a reactive power is positive when it flows into
the equipment. The value of an active or a reactive power is therefore negated when `Analog.positiveFlowIn` is `false`.

A measurement whose value is read is valid, unless the `MeasurementValueQuality` of the value has the validity `INVALID`.

CGMES defines `MeasurementValue.sensorAccuracy` as a percentage of the sensor maximum, so it is not a standard deviation.
The sensor accuracy is kept in the `cgmesSensorAccuracy` property of the measurement, and the standard deviation of the
measurement is left undefined.

## CgmesShortCircuitPostProcessor
<span style="color: red">TODO</span>

## EntsoeCategoryPostProcessor
<span style="color: red">TODO</span>

## PhaseAngleClock
<span style="color: red">TODO</span>