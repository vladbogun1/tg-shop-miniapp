package com.maxsolch.shop.procurement.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.procurement.domain.evidence.OcrPage;
import com.maxsolch.shop.procurement.domain.evidence.Reading.Box;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OcrHttpTest {

    @Test
    void theWordsGetTheirPlaceInThousandthsAndGarbageIsSkipped() throws Exception {
        OcrPage p = OcrHttp.page("p1", new ObjectMapper().readTree("""
                {"width": 1000, "height": 2000, "tokens": [
                  {"text": "细面 XSOFT", "polygon": [[100,500],[400,498],[400,540],[100,540]], "score": 0.97},
                  {"text": " ", "polygon": [[0,0],[1,1]], "score": 0.5},
                  {"text": "no place", "score": 0.9},
                  {"text": "outside", "polygon": [[-20,1990],[1100,2100]], "score": 0.4}]}"""));

        assertThat(p.words()).containsExactly(new OcrPage.Word("细面 XSOFT", 0.97, new Box(100, 249, 400, 270)),
                new OcrPage.Word("outside", 0.4, new Box(0, 995, 1000, 1000)));
        assertThat(OcrHttp.page("p1", new ObjectMapper().readTree("{}")).words()).isEmpty();
    }
}
