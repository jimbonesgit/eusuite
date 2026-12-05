package com.eumeter.eureferences

/** Invented works and documents shared by the tests. No real paper's reference list is copied here. */
object Samples {
    const val BIB = """
@string{jcs = "Journal of Coastal Studies"}

@comment{exported for a test}

@article{okafor2019,
  author  = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla},
  title   = {Tidal memory in estuarine sediments},
  journal = jcs,
  year    = 2019,
  volume  = {12},
  number  = {3},
  pages   = {45--67},
  doi     = {10.5555/jcs.2019.0345}
}

@book{tanaka2018,
  author    = {Tanaka, Hiro},
  title     = {The slow archive: {N}otes on keeping},
  publisher = {Harbour Lane Press},
  address   = {Leeds},
  edition   = {2},
  year      = {2018}
}

@article{brandt2021forget,
  author  = "Brandt, Eva and Tanaka, Hiro",
  title   = "Why do archives forget?",
  journal = "Memory Quarterly",
  year    = "2021",
  volume  = "8",
  number  = "1",
  pages   = "3-19"
}

@article{brandt2021ledger,
  author  = {Eva Brandt},
  title   = {The ledger and the tide},
  journal = {Memory Quarterly},
  year    = {2021},
  volume  = {8},
  number  = {4},
  pages   = {201--230}
}

@incollection{ferreira2020,
  author    = {Ferreira, Lu{\'i}s M. and Nov{\'a}k, Petra},
  title     = {Counting what counts},
  booktitle = {Measures of a life},
  editor    = {Adeyemi, Rotimi and Holm, Sigrid},
  publisher = {Tern Street Books},
  year      = {2020},
  pages     = {101--128}
}

@article{vanderberg2020,
  author  = {van der Berg, Hanneke and M{\"u}ller, J{\"o}rg and S{\o}rensen, Aksel and Garc{\'\i}a-Pe{\~n}a, In{\'e}s},
  title   = {Salt, silt and the long count},
  journal = {Annals of Shoreline Science},
  year    = {2020},
  volume  = {31},
  pages   = {e1042}
}

@techreport{nrho2020,
  author      = {{Northern Rivers Health Organization}},
  title       = {Annual water report},
  institution = {Northern Rivers Health Organization},
  year        = {2020},
  url         = {https://example.org/water-2020}
}
"""

    val library: ListLibrary by lazy { ListLibrary(BibTex.parse(BIB)) }
    fun work(key: String): Work = library.byKey(key)!!

    /** A tidy APA document: every citation has its entry and every entry is cited. */
    const val CLEAN = """Estuaries remember
==================

Sediment keeps a record of the tides (Okafor et al., 2019). Tanaka (2018, p. 14) calls this a slow archive,
and others agree (Brandt & Tanaka, 2021; Ferreira & Novák, 2020). The longest series comes from the north
(van der Berg et al., 2020; see also Northern Rivers Health Organization, 2020).

References

Brandt, E., & Tanaka, H. (2021). Why do archives forget? Memory Quarterly, 8(1), 3–19.
Ferreira, L. M., & Novák, P. (2020). Counting what counts. In R. Adeyemi & S. Holm (Eds.), Measures of a life (pp. 101–128). Tern Street Books.
Northern Rivers Health Organization. (2020). Annual water report. https://example.org/water-2020
Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345
Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.
van der Berg, H., Müller, J., Sørensen, A., & García-Peña, I. (2020). Salt, silt and the long count. Annals of Shoreline Science, 31, e1042.
"""
}
