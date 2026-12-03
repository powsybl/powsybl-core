# timeseries
The `timeseries` module is used to configure the time-series.

## Optional properties

**json-read-nesting-threshold**  
The `json-read-nesting-threshold` property is used when parsing time series in JSON format.
It limits the nesting level of operations ("binaryOp", "unaryOp"...) that will be parsed.
If the JSON file contains deeper nested operations than the defined value, an exception is thrown.
Setting this property to high values may lead to a JVM `StackOverflowError`.
The default value of this property is `500`.

## Examples
**YAML configuration:**
```yaml
timeseries:
    json-read-nesting-threshold: 200
```

**XML configuration:**
```xml
<timeseries>
    <json-read-nesting-threshold>200</json-read-nesting-threshold>
</timeseries>
```
