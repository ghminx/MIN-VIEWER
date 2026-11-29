package org.minviewer.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiOutputLanguageTest {
    @Test fun summaryRejectsMixedCaseEnglishWithoutLosingOriginalTerminology() {
        val request = AiRequest(AiSource(0, "연결된 녹지는 바람길을 만든다. GPU 사용량은 12 kWh이다."), AiTask.SUMMARY)
        assertTrue(AiOutputLanguage.hasMismatch(request, "연결된 녹지가 Wind길을 만듭니다."))
        assertFalse(AiOutputLanguage.hasMismatch(request, "녹지는 바람길을 만들고 GPU 사용량은 12 kWh입니다."))
    }

    @Test fun summaryRejectsUnexpectedThaiWithoutRejectingNamesAndUnits() {
        val request = AiRequest(AiSource(0, "전력 사용량은 12 kWh이고 Transformer가 등장한다."), AiTask.SUMMARY)
        assertTrue(AiOutputLanguage.hasMismatch(request, "측정은 완료됐으며 เชื่อม 전력 사용량은 12 kWh입니다."))
        assertTrue(AiOutputLanguage.hasMismatch(request, "공 parks 하나로 해결할 수 없으며 humidity도 기록합니다."))
        assertTrue(AiOutputLanguage.hasMismatch(request, "나무는 水분 증발로 주변을 시원하게 합니다."))
        assertFalse(AiOutputLanguage.hasMismatch(request, "전력 사용량은 12 kWh이며 Transformer가 등장합니다."))
    }

    @Test fun englishTranslationRejectsKoreanParagraphEvenAfterEnglishHeading() {
        val source = "도시의 녹지는 그늘을 만들고 증산 작용을 통해 온도를 낮춘다."
        val request = AiRequest(AiSource(0, source), AiTask.TRANSLATE)
        assertTrue(AiOutputLanguage.hasMismatch(request, "Urban green spaces\n$source"))
        assertFalse(AiOutputLanguage.hasMismatch(request, "Trees cool the air. The park is named 푸른공원."))
    }

    @Test fun translationUsesOnlySourceAndPlacesTargetLanguageAfterIt() {
        val request = AiRequest(AiSource(0, "원문"), AiTask.TRANSLATE, previousAnswer = "이전 요약")
        val prompt = AiPrompts.build(request)
        assertFalse(prompt.contains("이전 요약"))
        assertTrue(prompt.indexOf("Output only the complete English translation") > prompt.indexOf("{\"원문\":"))
    }

    @Test fun technicalTranslationRequestsPreservationOfOperationTargetsAndConditions() {
        val source = "If the scores are scaled, apply softmax to obtain weights on the values."
        val prompt = AiPrompts.build(AiRequest(AiSource(0, source), AiTask.TRANSLATE, "한국어"))
        assertTrue(prompt.contains(source))
        assertTrue(prompt.contains("연산 대상과 결과의 적용 대상"))
        assertTrue(prompt.contains("조건문을 단정문으로 바꾸지"))
    }
}
