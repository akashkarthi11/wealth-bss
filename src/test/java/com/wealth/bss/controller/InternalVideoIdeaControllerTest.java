package com.wealth.bss.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import com.wealth.bss.config.AllJobsSwitch;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfVideoIdeaService;
import com.wealth.common.generic.ApiResponseTemplate;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;

class InternalVideoIdeaControllerTest {

	private final IfVideoIdeaService ideas = mock(IfVideoIdeaService.class);
	private final IfRenderCloudService cloud = mock(IfRenderCloudService.class);
	private final AllJobsSwitch gate = new AllJobsSwitch();
	private final InternalVideoIdeaController controller = new InternalVideoIdeaController(ideas, new ApiResponseTemplate(), gate, cloud);

	@Test
	void theTickRunsTheDaysWorkAndThenTheOnlineGraphicsCheck() {
		when(ideas.runDue("k")).thenReturn(1);
		assertEquals(1, controller.runDue("k").getBody().getData());
		verify(cloud).tick();
	}

	@Test
	void aWrongServiceKeyStartsNoOnlineGraphicsCheck() {
		when(ideas.runDue("bad")).thenThrow(new KarthiException(BaseError.SERVICE_KEY_REJECTED));
		assertThrows(KarthiException.class, () -> controller.runDue("bad"));
		verify(cloud, never()).tick();
	}

	@Test
	void withTheOverallSwitchOffNothingIsStarted() {
		gate.set(false);
		assertEquals(0, controller.runDue("k").getBody().getData());
		verify(ideas, never()).runDue(any());
		verify(cloud, never()).tick();
	}
}
