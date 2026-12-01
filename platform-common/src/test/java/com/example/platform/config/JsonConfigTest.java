package com.example.platform.config;

import com.example.platform.events.TransactionRecorded;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class JsonConfigTest {

    @Test
    void decimalsSurviveATreeRoundTripExactly() throws Exception {
        var builder = new Jackson2ObjectMapperBuilder();
        new JsonConfig().exactDecimals().customize(builder);
        var json = builder.build();

        var tree = json.readTree("""
                {"amount":25.00,"balanceAfter":12345678901234567.89,"type":"DEPOSIT"}
                """);
        var event = json.treeToValue(tree, TransactionRecorded.class);

        assertThat(event.amount()).isEqualTo(new BigDecimal("25.00"));
        assertThat(event.balanceAfter()).isEqualTo(new BigDecimal("12345678901234567.89"));
    }
}
