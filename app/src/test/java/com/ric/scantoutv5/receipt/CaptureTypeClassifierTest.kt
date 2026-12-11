package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureTypeClassifierTest {
    @Test fun photo_sans_texte() {
        assertEquals(TypeCapture.PHOTO, CaptureTypeClassifier.classer(""))
        assertEquals(TypeCapture.PHOTO, CaptureTypeClassifier.classer("  \n ok "))
    }

    @Test fun ticket_detecte() {
        val t = "SUPERMARCHE\n12/03/2026 14:32\nTOTAL TTC 24,50\nTVA 20% 4,08\nCB ****1234"
        assertEquals(TypeCapture.TICKET, CaptureTypeClassifier.classer(t))
    }

    @Test fun etiquette_serie() {
        val t = "REF AB-12345678\nSN XK9P2M7Q4L\n230V 50Hz"
        assertEquals(TypeCapture.ETIQUETTE, CaptureTypeClassifier.classer(t))
    }

    @Test fun document_generique() {
        val t = "Bonjour, suite à notre entretien du mois dernier, veuillez trouver ci-joint le compte rendu complet de la réunion avec les décisions prises et les actions à mener dans les prochaines semaines. Cordialement."
        assertEquals(TypeCapture.DOCUMENT, CaptureTypeClassifier.classer(t))
    }
}
