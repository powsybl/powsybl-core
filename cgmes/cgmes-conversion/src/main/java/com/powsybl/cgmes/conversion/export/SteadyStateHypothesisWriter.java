/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesDifferenceXmlWriter;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectXmlWriter;
import com.powsybl.iidm.network.Network;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.util.Collection;

import static com.powsybl.cgmes.model.CgmesNamespace.DM_NAMESPACE;

/**
 * <p>The serialization of the CGMES Steady State Hypothesis profile.</p>
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class SteadyStateHypothesisWriter extends AbstractCgmesWriter {

    private final CgmesObjectXmlWriter objectWriter;

    /**
     * Create a {@link SteadyStateHypothesisWriter} instance for writing the CGMES Steady State Hypothesis profile.
     *
     * @param writer the {@link XMLStreamWriter} to serialize the CGMES Steady State Hypothesis profile.
     * @param context the {@link CgmesExportContext} containing the export context.
     */
    public SteadyStateHypothesisWriter(XMLStreamWriter writer, CgmesExportContext context) {
        super(writer, context);
        objectWriter = new CgmesObjectXmlWriter(writer, cimNamespace, this::toRdfAbout);
    }

    /**
     * Write the given object to the CGMES Steady State Hypothesis profile.
     */
    public void write(CgmesObject cgmesObject) throws XMLStreamException {
        objectWriter.write(cgmesObject);
    }

    /**
     * Write the given objects as a complete file of the CGMES Steady State Hypothesis profile:
     * the RDF root, the FullModel element with the metadata of the given model, and the objects, in the given order.
     * Use it to write the objects of {@link SteadyStateHypothesisExport#export}, or a subset of them.
     */
    public void writeObjects(Network network, CgmesMetadataModel model, Collection<CgmesObject> objects) throws XMLStreamException {
        writeRdfRoot();
        writeModelDescription(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, model);
        for (CgmesObject cgmesObject : objects) {
            write(cgmesObject);
        }
        writeEndDocument();
    }

    /**
     * Write the given difference as a complete difference model of the CGMES Steady State Hypothesis profile:
     * the RDF root, the DifferenceModel element with the metadata of the given model, and the containers of the differences.
     */
    public void writeDifference(Network network, CgmesMetadataModel model, CgmesDifference difference) throws XMLStreamException {
        writer.setPrefix("dm", DM_NAMESPACE);
        writeRdfRoot();
        writer.writeNamespace("dm", DM_NAMESPACE);
        CgmesExportUtil.writeDifferenceModelStart(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, writer, model, context);
        new CgmesDifferenceXmlWriter(writer, cimNamespace, this::toRdfAbout).write(difference);
        writeEnd();
        writeEndDocument();
    }
}
