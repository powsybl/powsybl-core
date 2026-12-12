# Going further

## Tutorial: build the "four substations" network

This tutorial shows how to build, step by step, the test network returned by `FourSubstationsNodeBreakerFactory.create()` (module `iidm-test`). The network contains:

- 4 substations and 5 voltage levels, all in node/breaker topology;
- 5 generators, 6 loads, 1 shunt compensator, 1 static VAR compensator;
- 1 two-winding transformer, 2 lines, 2 HVDC lines (one VSC-based, one LCC-based).

Each step shows one representative pattern. The remaining equipment is listed at the end.

The code uses these imports:

```java
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.regulation.RegulationMode;
import java.time.ZonedDateTime;
```

### Step 1: Create the network

```java
Network network = NetworkFactory.findDefault().createNetwork("fourSubstations", "test");
network.setCaseDate(ZonedDateTime.parse("2017-06-25T17:43:00.000+01:00"));
network.setForecastDistance(0);
```

### Step 2: Create substations and voltage levels

A network is organized as substations containing voltage levels. In this tutorial, each voltage level uses the `NODE_BREAKER` topology, so you must describe its busbars and switches.

```java
Substation s1 = network.newSubstation().setId("S1").add();
VoltageLevel s1vl1 = s1.newVoltageLevel()
    .setId("S1VL1")
    .setNominalV(225.0)
    .setLowVoltageLimit(220.0)
    .setHighVoltageLimit(240.0)
    .setTopologyKind(TopologyKind.NODE_BREAKER)
    .add();
s1vl1.getNodeBreakerView().newBusbarSection().setId("S1VL1_BBS").setNode(0).add();

VoltageLevel s1vl2 = s1.newVoltageLevel()
    .setId("S1VL2")
    .setNominalV(400.0)
    .setLowVoltageLimit(390.0)
    .setHighVoltageLimit(440.0)
    .setTopologyKind(TopologyKind.NODE_BREAKER)
    .add();
s1vl2.getNodeBreakerView().newBusbarSection().setId("S1VL2_BBS1").setNode(0).add();
s1vl2.getNodeBreakerView().newBusbarSection().setId("S1VL2_BBS2").setNode(1).add();
```

The other substations follow the same pattern, but with a single voltage level and a single busbar section:

| Substation | Voltage level | Nominal voltage (kV) | Busbar section (node) |
|------------|---------------|----------------------|-----------------------|
| S2 | S2VL1 | 400 | S2VL1_BBS (0) |
| S3 | S3VL1 | 400 | S3VL1_BBS (0) |
| S4 | S4VL1 | 400 | S4VL1_BBS (0) |

### Step 3: Understand nodes and switches

In a node/breaker voltage level, each **node** is a connection point defined by an integer. Equipment attaches to a node with `setNode(...)`. A **switch** links two nodes and is either a `BREAKER` or a `DISCONNECTOR`. Its `open` flag sets the initial state.

The factory uses one helper for every switch. You can copy it:

```java
private static void createSwitch(VoltageLevel vl, String id, SwitchKind kind, boolean open, int node1, int node2) {
    vl.getNodeBreakerView().newSwitch()
        .setId(id)
        .setName(id)
        .setKind(kind)
        .setRetained(kind == SwitchKind.BREAKER)
        .setOpen(open)
        .setFictitious(false)
        .setNode1(node1)
        .setNode2(node2)
        .add();
}
```

In this test network, a typical feeder is wired as: busbar node → disconnector → breaker → equipment node. Node numbers must be unique within a voltage level.

### Step 4: Connect a load

Load `LD1` sits on `S1VL1`. It connects to the busbar (node 0) through a disconnector (0 → 1) and a breaker (1 → 2), and sits on node 2.

```java
createSwitch(s1vl1, "S1VL1_BBS_LD1_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 0, 1);
createSwitch(s1vl1, "S1VL1_LD1_BREAKER", SwitchKind.BREAKER, false, 1, 2);

Load load1 = s1vl1.newLoad()
    .setId("LD1")
    .setLoadType(LoadType.UNDEFINED)
    .setP0(80)
    .setQ0(10)
    .setNode(2)
    .add();
```

### Step 5: Connect a generator

Thermal generator `GTH1` sits on `S2VL1`, using the same pattern (0 → 1 → 2).

```java
VoltageLevel s2vl1 = network.getVoltageLevel("S2VL1");
createSwitch(s2vl1, "S2VL1_BBS_GTH1_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 0, 1);
createSwitch(s2vl1, "S2VL1_GTH1_BREAKER", SwitchKind.BREAKER, false, 1, 2);

Generator gth1 = s2vl1.newGenerator()
    .setId("GTH1")
    .setEnergySource(EnergySource.THERMAL)
    .setMinP(0.0)
    .setMaxP(100.0)
    .setTargetP(100.0)
    .setLocalTargetQ(70)
    .setLocalTargetV(400)
    .setNode(2)
    .add();
gth1.newReactiveCapabilityCurve()
    .beginPoint().setP(0.0).setMinQ(-76.8).setMaxQ(77.4).endPoint()
    .beginPoint().setP(100.0).setMinQ(-73.514).setMaxQ(76.4).endPoint()
    .add();
```

Here, the generator has reactive power limits defined via a reactive capability curve. The acceptable domain is defined by the following (p ; q) points: (0 ; -76.8), (0 ; 77.4), (100 ; -73.514) and (100 ; 76.4). 

### Step 6: Add a two-winding transformer

Transformer `TWT` links `S1VL1` (node 4) and `S1VL2` (node 3). On `S1VL2`, the disconnector to `BBS2` is deliberately open, so the transformer connects only to `BBS1`.

```java
Substation s1 = network.getSubstation("S1");
VoltageLevel s1vl1 = network.getVoltageLevel("S1VL1");
VoltageLevel s1vl2 = network.getVoltageLevel("S1VL2");

createSwitch(s1vl1, "S1VL1_BBS_TWT_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 0, 3);
createSwitch(s1vl1, "S1VL1_TWT_BREAKER", SwitchKind.BREAKER, false, 3, 4);
createSwitch(s1vl2, "S1VL2_BBS1_TWT_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 0, 2);
createSwitch(s1vl2, "S1VL2_BBS2_TWT_DISCONNECTOR", SwitchKind.DISCONNECTOR, true, 1, 2);
createSwitch(s1vl2, "S1VL2_TWT_BREAKER", SwitchKind.BREAKER, false, 2, 3);

TwoWindingsTransformer twt = s1.newTwoWindingsTransformer()
    .setId("TWT")
    .setR(2.0)
    .setX(14.745)
    .setG(0.0)
    .setB(3.2E-5)
    .setRatedU1(225.0)
    .setRatedU2(400.0)
    .setVoltageLevel1("S1VL1")
    .setNode1(4)
    .setVoltageLevel2("S1VL2")
    .setNode2(3)
    .add();
```

The factory also adds operational limits and tap changers to `TWT`. They are omitted here to keep the tutorial short. See [phase tap changer](additional.md#phase-tap-changer) and [ratio tap changer](additional.md#ratio-tap-changer).

### Step 7: Connect two substations with a line

Line `LINE_S2S3` connects `S2VL1` (node 6) and `S3VL1` (node 2). Each end has its own disconnector and breaker. The line parameters are the series impedance `R` and `X`, and the shunt admittances `G` and `B` on each side (set to zero here).

```java
VoltageLevel s3vl1 = network.getVoltageLevel("S3VL1");

createSwitch(s2vl1, "S2VL1_BBS_LINES2S3_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 0, 5);
createSwitch(s2vl1, "S2VL1_LINES2S3_BREAKER", SwitchKind.BREAKER, false, 5, 6);
createSwitch(s3vl1, "S3VL1_BBS_LINES2S3_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 0, 1);
createSwitch(s3vl1, "S3VL1_LINES2S3_BREAKER", SwitchKind.BREAKER, false, 1, 2);

network.newLine()
    .setId("LINE_S2S3")
    .setR(0.009999999)
    .setX(19.100000024)
    .setG1(0.0)
    .setB1(0.0)
    .setG2(0.0)
    .setB2(0.0)
    .setVoltageLevel1("S2VL1")
    .setNode1(6)
    .setVoltageLevel2("S3VL1")
    .setNode2(2)
    .add();
```

### Step 8: Add converter stations and an HVDC line (reduced DC model)

An HVDC line does not connect equipment directly. It links two **converter stations**, created in voltage levels like any other equipment. `HVDC1` uses a VSC station on each side:

- `VSC1` on `S1VL2`, node 5, fed from `BBS2`;
- `VSC2` on `S2VL1`, node 4.

```java
createSwitch(s1vl2, "S1VL2_BBS1_VSC1_DISCONNECTOR", SwitchKind.DISCONNECTOR, true, 0, 4);
createSwitch(s1vl2, "S1VL2_BBS2_VSC1_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 1, 4);
createSwitch(s1vl2, "S1VL2_VSC1_BREAKER", SwitchKind.BREAKER, false, 4, 5);
s1vl2.newVscConverterStation()
    .setId("VSC1")
    .setName("VSC1")
    .setNode(5)
    .setLossFactor(1.1f)
    .newVoltageRegulation()
        .withMode(RegulationMode.VOLTAGE)
        .add()
    .setLocalTargetV(400)
    .setLocalTargetQ(500)
    .add();

createSwitch(s2vl1, "S2VL1_BBS_VSC2_DISCONNECTOR", SwitchKind.DISCONNECTOR, false, 0, 3);
createSwitch(s2vl1, "S2VL1_VSC2_BREAKER", SwitchKind.BREAKER, false, 3, 4);
VscConverterStation vsc2 = s2vl1.newVscConverterStation()
    .setId("VSC2")
    .setName("VSC2")
    .setNode(4)
    .setLossFactor(1.1f)
    .setLocalTargetV(0)
    .setLocalTargetQ(120)
    .add();
vsc2.newMinMaxReactiveLimits().setMinQ(-400.0).setMaxQ(500.0).add();

network.newHvdcLine()
    .setId("HVDC1")
    .setName("HVDC1")
    .setConverterStationId1("VSC1")
    .setConverterStationId2("VSC2")
    .setR(1)
    .setNominalV(400)
    .setConvertersMode(HvdcLine.ConvertersMode.SIDE_1_RECTIFIER_SIDE_2_INVERTER)
    .setMaxP(300.0)
    .setActivePowerSetpoint(10)
    .add();
```

`HVDC2` (between `S1` and `S3`) follows the same logic with LCC stations: `LCC1` on `S1VL2` and `LCC2` on `S3VL1`. Create them with `newLccConverterStation()` (which takes `setPowerFactor()` and `setLossFactor()`), then link them with `newHvdcLine()`.

### Step 9: Set the steady-state values

The topology is now complete. The factory also sets the steady-state values (flows, voltages and angles) so the network is ready for simulations. For example:

```java
network.getLoad("LD1").getTerminal().setP(80.0).setQ(10.0);
network.getBusbarSection("S1VL1_BBS").getTerminal().getBusView().getBus()
    .setV(224.6139)
    .setAngle(2.2822);
```

### Remaining equipment

Once you have seen the patterns above, the rest is built the same way:

| Voltage level | Equipment | ID(s) | Node(s) |
|---------------|-----------|-------|---------|
| S1VL2 | Loads (fed from `BBS2`, with an extra disconnector to `BBS1`) | `LD2`, `LD3`, `LD4` | 13, 15, 17 |
| S1VL2 | Hydro generators (fed from `BBS1`, with an extra disconnector to `BBS2`) | `GH1`, `GH2`, `GH3` | 7, 9, 11 |
| S1VL2 | Shunt compensator | `SHUNT` | 19 |
| S1VL2 | LCC converter station | `LCC1` | 21 |
| S1VL2 | Coupler between `BBS1` and `BBS2` | `S1VL2_COUPLER` | 22, 23 |
| S3VL1 | Load | `LD5` | 4 |
| S3VL1 | Thermal generator | `GTH2` | 6 |
| S3VL1 | LCC converter station | `LCC2` | 10 |
| S4VL1 | Load | `LD6` | 2 |
| S4VL1 | Static VAR compensator | `SVC` | 4 |
| S3VL1 — S4VL1 | Line | `LINE_S3S4` | 8 — 6 |

The full source is in `iidm/iidm-test/src/main/java/com/powsybl/iidm/network/test/FourSubstationsNodeBreakerFactory.java`. Use it as the reference for exact values such as reactive capability curves and tap changer steps.
