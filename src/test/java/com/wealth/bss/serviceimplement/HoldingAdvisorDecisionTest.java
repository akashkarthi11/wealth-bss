package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Timestamp;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.wealth.bss.common.model.entity.WealthHoldingDetailEntity;
import com.wealth.common.assembler.GenericAssembler;
import com.wealth.common.model.dto.invest.HoldingDto;

// The Stock Advisor verdict of a stock rides on the holding row: the entity fields are copied to the holding the screen gets.
class HoldingAdvisorDecisionTest {

	@Test
	void theLatestAdvisorDecisionAndItsTimeAreCopiedToTheHolding() {
		WealthHoldingDetailEntity row = new WealthHoldingDetailEntity();
		row.setSymbol("BEL");
		row.setAdvisorDecision("HOLD");
		row.setAdvisorAt(Timestamp.from(Instant.parse("2026-11-30T14:52:31Z")));

		HoldingDto dto = GenericAssembler.toDTO(row, HoldingDto.class);

		assertEquals("HOLD", dto.getAdvisorDecision());
		assertEquals(Timestamp.from(Instant.parse("2026-11-30T14:52:31Z")), dto.getAdvisorAt());
	}

	@Test
	void aStockNeverRunHasNoDecision() {
		WealthHoldingDetailEntity row = new WealthHoldingDetailEntity();
		row.setSymbol("HAL");

		HoldingDto dto = GenericAssembler.toDTO(row, HoldingDto.class);

		assertNull(dto.getAdvisorDecision());
		assertNull(dto.getAdvisorAt());
	}
}
