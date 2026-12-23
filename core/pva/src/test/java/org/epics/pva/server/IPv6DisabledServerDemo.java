/*******************************************************************************
 * Copyright (c) 2026 Oak Ridge National Laboratory.
 * Copyright (c) 2026 Brookhaven National Laboratory.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 ******************************************************************************/
package org.epics.pva.server;

/** Start a server with IPv6 disabled and the default address list.
 *
 *  Run without {@code EPICS_PVAS_INTF_ADDR_LIST} in the process environment
 *  to exercise the built-in default.
 */
@SuppressWarnings("nls")
public class IPv6DisabledServerDemo
{
    public static void main(String[] args) throws Exception
    {
        System.clearProperty("EPICS_PVAS_INTF_ADDR_LIST");
        System.setProperty("EPICS_PVA_ENABLE_IPV6", "NO");
        try (final PVAServer server = new PVAServer())
        {
            System.out.println("PVAServer started, TCP " + server.getTCPAddress(false));
        }
    }
}
