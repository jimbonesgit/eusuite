package com.eumeter.desk

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.InputStream

/** What a tab dragged between family apps carries: [TabWire.MIME] and nothing else, so nothing else can read it. */
class TabDragKind(private val drag: TabWire.Drag) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(FLAVOR)
    override fun isDataFlavorSupported(f: DataFlavor?): Boolean = f == FLAVOR
    override fun getTransferData(f: DataFlavor?): Any {
        if (f != FLAVOR) throw UnsupportedFlavorException(f)
        return drag.text().byteInputStream()
    }

    companion object {
        val FLAVOR: DataFlavor = DataFlavor("${TabWire.MIME};class=java.io.InputStream").also { f ->
            runCatching {
                (SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap).let { m ->
                    m.addUnencodedNativeForFlavor(f, TabWire.MIME)
                    m.addFlavorForUnencodedNative(TabWire.MIME, f)
                }
            }
        }

        fun carried(t: Transferable?): Boolean = runCatching { t?.isDataFlavorSupported(FLAVOR) == true }.getOrDefault(false)

        fun read(t: Transferable?): TabWire.Drag? = runCatching {
            (t?.getTransferData(FLAVOR) as? InputStream)?.use { TabWire.Drag.parse(it.readNBytes(1_001).toString(Charsets.UTF_8)) }
        }.getOrNull()
    }
}
