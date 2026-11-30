/**
 * Copyright (c) 2025, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.data;

import java.util.Objects;

/**
 * The result of the validation of an element: the data used to validate it, and whether it is valid.
 *
 * @param data      the data of the validated element
 * @param validated {@code true} if the element is valid
 * @param <T>       the type of the element data
 *
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public record Validated<T>(T data, boolean validated) {
    public Validated {
        Objects.requireNonNull(data);
    }
}
