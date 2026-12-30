/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant;

import io.bootique.annotation.BQConfig;
import io.bootique.annotation.BQConfigProperty;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * List prices of an AI model in US dollars per million tokens, for the estimated cost of the assistant's usage.
 */
@BQConfig("Prices of an AI model in USD per million tokens")
public class ModelPrice {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    public static final int COST_SCALE = 6;

    private BigDecimal input = BigDecimal.ZERO;
    private BigDecimal output = BigDecimal.ZERO;
    private BigDecimal cacheRead = BigDecimal.ZERO;
    private BigDecimal cacheWrite = BigDecimal.ZERO;

    public ModelPrice() {
    }

    public ModelPrice(String input, String output, String cacheRead, String cacheWrite) {
        this.input = new BigDecimal(input);
        this.output = new BigDecimal(output);
        this.cacheRead = new BigDecimal(cacheRead);
        this.cacheWrite = new BigDecimal(cacheWrite);
    }

    /**
     * @return the cost of the tokens in US dollars, rounded to a millionth of a dollar
     */
    public BigDecimal cost(long inputTokens, long outputTokens, long cacheReadTokens, long cacheWriteTokens) {
        BigDecimal perMillion = input.multiply(BigDecimal.valueOf(inputTokens))
                .add(output.multiply(BigDecimal.valueOf(outputTokens)))
                .add(cacheRead.multiply(BigDecimal.valueOf(cacheReadTokens)))
                .add(cacheWrite.multiply(BigDecimal.valueOf(cacheWriteTokens)));
        return perMillion.divide(MILLION, COST_SCALE, RoundingMode.HALF_UP);
    }

    public BigDecimal getInput() {
        return input;
    }

    @BQConfigProperty("USD per million input tokens")
    public void setInput(BigDecimal input) {
        this.input = orZero(input);
    }

    public BigDecimal getOutput() {
        return output;
    }

    @BQConfigProperty("USD per million output tokens, thinking included")
    public void setOutput(BigDecimal output) {
        this.output = orZero(output);
    }

    public BigDecimal getCacheRead() {
        return cacheRead;
    }

    @BQConfigProperty("USD per million input tokens read from the prompt cache")
    public void setCacheRead(BigDecimal cacheRead) {
        this.cacheRead = orZero(cacheRead);
    }

    public BigDecimal getCacheWrite() {
        return cacheWrite;
    }

    @BQConfigProperty("USD per million input tokens written to the prompt cache")
    public void setCacheWrite(BigDecimal cacheWrite) {
        this.cacheWrite = orZero(cacheWrite);
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
