package com.eumeter.eumessages

import java.io.InputStream

/** Signal's export into the phone's store (the reader itself is the computer's too: shared/SignalExport.kt). */
fun SignalExport.import(input: InputStream, store: Store, pkg: String): Imported =
    import(input, { title, group, addr -> store.convForImport(pkg, title, group, addr) }, { sender, text, time, out -> Incoming(sender, text, time, out) }, store::importMessages)
