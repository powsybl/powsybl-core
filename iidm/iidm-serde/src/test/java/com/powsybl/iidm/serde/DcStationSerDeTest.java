/**
 * Copyright (c) 2026, SuperGrid Institute (https://www.supergrid-institute.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.serde;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.DcNode;
import com.powsybl.iidm.network.DcStation;
import com.powsybl.iidm.network.Network;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import static com.powsybl.iidm.serde.IidmSerDeConstants.CURRENT_IIDM_VERSION;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Baptiste Perreyon {@literal <baptiste.perreyon at supergrid-institute.com>}
 */
class DcStationSerDeTest extends AbstractIidmSerDeTest {

    @Test
    void baseTest() throws IOException {
        Network network = createNetwork();

        // Check current version
        Network readNetwork = allFormatsRoundTripTest(network, "/dcStationRoundTripRef.xml", CURRENT_IIDM_VERSION);

        DcStation dcStation = readNetwork.getDcStation("dcStation");
        assertNotNull(dcStation);
        assertEquals("propertyValue", dcStation.getProperty("propertyName"));
        assertEquals(Set.of("dcStationAlias"), dcStation.getAliases());

        List<DcNode> dcNodes = dcStation.getDcNodeStream().toList();
        assertEquals(1, dcNodes.size());
        DcNode dcNode1 = dcNodes.getFirst();
        assertEquals("dcNode1", dcNode1.getId());
        assertSame(dcStation, dcNode1.getNullableDcStation());

        DcNode dcNode2 = network.getDcNode("dcNode2");
        assertNull(dcNode2.getNullableDcStation());

        // backward compatibility - checks from version 1.20
        allFormatsRoundTripFromVersionedXmlFromMinToCurrentVersionTest("/dcStationRoundTripRef.xml", IidmVersion.V_1_19);  // FIXME V_1_20
    }

    @Test
    void testNotSupported() throws IOException {
        Network network = createNetwork();

        // Check it fails for all versions < 1.20
        testForAllPreviousVersions(IidmVersion.V_1_19, version -> {   // FIXME, set to V_1_20
            ExportOptions options = new ExportOptions().setVersion(version.toString("."));
            Path path = tmpDir.resolve("fail");
            PowsyblException e = assertThrows(PowsyblException.class, () -> NetworkSerDe.write(network, options, path));
            assertEquals("network.dcStation is not supported for IIDM version " + version.toString(".") + ". IIDM version should be >= 1.19", e.getMessage());
        });

        // check it doesn't fail for version 1.19 if IidmVersionIncompatibilityBehavior is to log error
        var options = new ExportOptions().setIidmVersionIncompatibilityBehavior(ExportOptions.IidmVersionIncompatibilityBehavior.LOG_ERROR);
        testWriteVersionedXml(network, options, "dcStationNotSupported.xml", IidmVersion.V_1_18); // FIXME, set to V_1_19
    }

    /**
     * Create a minimalist network with one DC station containing one DC Node
     */
    private Network createNetwork() {
        Network network = Network.create("test", "test");
        network.setCaseDate(ZonedDateTime.parse("2026-12-09T13:20:30.000+01:00"));
        DcStation dcStation = network.newDcStation().setId("dcStation").add();
        dcStation.setProperty("propertyName", "propertyValue");
        dcStation.addAlias("dcStationAlias");
        dcStation.newDcNode().setId("dcNode1").setNominalV(500.).add();  // Inside the station
        network.newDcNode().setId("dcNode2").setNominalV(500.).add();  // Outside the station
        return network;
    }
}
