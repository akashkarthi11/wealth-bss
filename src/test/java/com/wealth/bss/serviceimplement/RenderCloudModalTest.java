package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao.Cloud;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.config.KaggleClient;
import com.wealth.bss.config.ModalClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

// Modal beside Kaggle: one account, started over the web, after Kaggle, and never past its money limit. All values are made up.
class RenderCloudModalTest {

	private static final String WORKER_KEY = "w".repeat(36) + "7k1d";
	private static final String KAGGLE_KEY = "k".repeat(28) + "wxyz";
	private static final String MODAL_ID = "44444444-4444-4444-8444-444444444444";
	private static final String KAGGLE_ID = "11111111-1111-4111-8111-111111111111";
	private static final KaggleClient.Result OK = new KaggleClient.Result(KaggleClient.Answer.OK, "");
	// One dollar an hour, so 60 minutes are 100 cents.
	private static final int CENTS_HOUR = 100;

	private final IfWealthRenderCloudDao dao = mock(IfWealthRenderCloudDao.class);
	private final IfWealthRenderDao renderDao = mock(IfWealthRenderDao.class);
	private final IfWealthCharacterDao characterDao = mock(IfWealthCharacterDao.class);
	private final KaggleClient kaggle = mock(KaggleClient.class);
	private final ModalClient modal = mock(ModalClient.class);
	private final SettingsCipher cipher = mock(SettingsCipher.class);
	private final IfRequestContextService context = mock(IfRequestContextService.class);
	private RenderCloudServiceImple service;

	@BeforeEach
	void setUp() {
		RequestHeaderUtil.setUserId("user");
		when(cipher.isConfigured()).thenReturn(true);
		when(cipher.encrypt(WORKER_KEY)).thenReturn("locked-modal");
		when(cipher.decrypt("locked-modal")).thenReturn(WORKER_KEY);
		when(cipher.decrypt("locked")).thenReturn(KAGGLE_KEY);
		when(dao.openRun(anyString(), anyString())).thenReturn(true);
		when(dao.waitingFor(anyString(), any())).thenReturn(1);
		when(renderDao.insertLaptop(anyString(), anyString(), anyString(), anyString())).thenReturn("laptop");
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(OK);
		when(kaggle.owner(anyString(), anyString())).thenReturn("");
		when(modal.check(anyString(), anyString())).thenReturn(OK);
		when(modal.start(anyString(), anyString(), anyString(), anyString(), anyInt())).thenReturn(OK);
		when(modal.startShots(anyString(), anyString(), anyString(), anyString(), anyInt())).thenReturn(OK);
		when(modal.stop(anyString(), anyString())).thenReturn(OK);
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, modal, CENTS_HOUR, cipher, context, "https://wealth.example", Runnable::run);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static Cloud modalRow(String state, String laptopId, int moneyMax, long monthMinutes, long runSeconds, long silentSeconds) {
		return new Cloud(MODAL_ID, "user", "meera-videos", "locked-modal", "7k1d", 25, true, state, "", laptopId, "2027-01-02T10:00:00Z", 0, runSeconds, silentSeconds, "Me", "modal", moneyMax,
				monthMinutes);
	}

	private static Cloud kaggleRow(String state) {
		return new Cloud(KAGGLE_ID, "user", "meera-k", "locked", "wxyz", 25, true, state, "", null, "2027-01-01T10:00:00Z", 0, -1, -1, "Me");
	}

	private void savedModal(Cloud... clouds) {
		when(dao.findModal("user")).thenReturn(List.of(clouds));
		for (Cloud cloud : clouds) {
			when(dao.findOne("user", cloud.id())).thenReturn(cloud);
		}
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setCall(name);
		request.setData(data);
		return service.owner(request);
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> modals(AiCallResultDto result) {
		return (List<Map<String, Object>>) result.getData().get("modal");
	}

	@Test
	void aWorkerKeyTheWorkerAcceptsIsSavedLockedWithItsMoneyLimit() {
		AiCallResultDto result = call("modal-save", Map.of("account", "meera-videos", "key", WORKER_KEY, "moneyMax", 10));
		assertTrue(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_MODAL_SAVED, result.getNote());
		verify(modal).check("meera-videos", WORKER_KEY);
		verify(dao).insertModal("user", "meera-videos", "locked-modal", "7k1d", 10, true);
		verify(kaggle, never()).check(anyString(), anyString());
	}

	@Test
	void theMoneyLimitNeverGoesPastTwentyFiveDollars() {
		call("modal-save", Map.of("account", "meera-videos", "key", WORKER_KEY, "moneyMax", 500));
		verify(dao).insertModal("user", "meera-videos", "locked-modal", "7k1d", RenderCloudServiceImple.MONEY_MAX, true);
	}

	@Test
	void aKeyTheWorkerRefusesIsNotSaved() {
		when(modal.check(anyString(), anyString())).thenReturn(new KaggleClient.Result(KaggleClient.Answer.KEY_REFUSED, ""));
		AiCallResultDto result = call("modal-save", Map.of("account", "meera-videos", "key", WORKER_KEY));
		assertFalse(result.isOk());
		assertEquals("Modal did not accept the key.", result.getNote());
		verify(dao, never()).insertModal(anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
	}

	@Test
	void onlyOneModalAccountIsKept() {
		savedModal(modalRow("ready", null, 25, 0, -1, -1));
		AiCallResultDto result = call("modal-save", Map.of("account", "another-space", "key", WORKER_KEY, "id", "55555555-5555-4555-8555-555555555555"));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_MODAL_MOST, result.getNote());
		verify(dao, never()).insertModal(anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean());
	}

	@Test
	void theViewShowsModalApartFromKaggleWithItsMoneyAndNeverTheKey() {
		savedModal(modalRow("ready", null, 25, 90, -1, -1));
		AiCallResultDto result = call("view", Map.of());
		Map<String, Object> shown = modals(result).get(0);
		assertEquals("modal", shown.get("provider"));
		assertEquals(25, shown.get("moneyMax"));
		assertEquals(150L, shown.get("usedCents"));
		assertFalse(result.getData().toString().contains(WORKER_KEY));
		assertFalse(result.getData().toString().contains("locked-modal"));
		assertEquals(List.of(), result.getData().get("clouds"));
	}

	@Test
	void testNowStartsTheWorkerWithAFreshRenderKeyAndTheSite() {
		savedModal(modalRow("ready", null, 25, 0, -1, -1));
		AiCallResultDto result = call("test", Map.of("id", MODAL_ID));
		assertTrue(result.isOk());
		assertEquals("Modal is starting. It shows as a laptop when it is ready, in a few minutes.", result.getNote());
		verify(modal).start(eq("meera-videos"), eq(WORKER_KEY), eq("https://wealth.example"), anyString(), eq(RenderCloudServiceImple.IDLE_MINUTES));
		verify(renderDao).insertLaptop(eq("user"), eq("Modal"), anyString(), anyString());
		verify(kaggle, never()).push(anyString(), anyString(), anyString(), anyString(), anyString());
		verify(dao).saveState(MODAL_ID, RenderCloudServiceImple.STARTING, "");
	}

	@Test
	void nothingStartsOnceTheMonthsMoneyIsUsed() {
		// 10 dollars at a dollar an hour: 600 minutes.
		savedModal(modalRow("ready", null, 10, 600, -1, -1));
		AiCallResultDto result = call("test", Map.of("id", MODAL_ID));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_MONEY, result.getNote());
		verify(modal, never()).start(anyString(), anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void aWorkingSessionIsStoppedWhenTheMoneyRunsOut() {
		Cloud working = modalRow("working", "laptop", 10, 600, 900, 20);
		when(dao.findAll()).thenReturn(List.of(working));
		service.tick();
		verify(modal).stop("meera-videos", WORKER_KEY);
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(dao).closeRun(eq(MODAL_ID), eq(RenderCloudServiceImple.NOTE_MONEY), anyString());
	}

	@Test
	void aWaitingPartGoesToKaggleFirstAndModalIsNotStarted() {
		Cloud kaggleFree = kaggleRow("ready");
		Cloud modalFree = modalRow("ready", null, 25, 0, -1, -1);
		// Modal first in the list: the order is the service's, not the list's.
		when(dao.findAll()).thenReturn(List.of(modalFree, kaggleFree));
		when(dao.waiting("user")).thenReturn(1);
		service.tick();
		verify(kaggle).push(anyString(), anyString(), anyString(), anyString(), anyString());
		verify(modal, never()).start(anyString(), anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void aSecondWaitingPartGoesToModalAfterKaggle() {
		Cloud kaggleFree = kaggleRow("ready");
		Cloud modalFree = modalRow("ready", null, 25, 0, -1, -1);
		when(dao.findAll()).thenReturn(List.of(modalFree, kaggleFree));
		when(dao.waiting("user")).thenReturn(2);
		service.tick();
		InOrder order = inOrder(kaggle, modal);
		order.verify(kaggle).push(anyString(), anyString(), anyString(), anyString(), anyString());
		order.verify(modal).start(anyString(), anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void aSessionWhoseMachineIsOffIsClosedAtOnceAsDone() {
		Cloud quiet = modalRow("working", "laptop", 25, 30, 1200, 200);
		when(dao.findAll()).thenReturn(List.of(quiet));
		when(modal.idle("meera-videos", WORKER_KEY)).thenReturn(true);
		service.tick();
		verify(dao).closeRun(eq(MODAL_ID), eq("done"), anyString());
		verify(dao).saveState(MODAL_ID, RenderCloudServiceImple.READY, "");
	}

	@Test
	void aQuietSessionWhoseMachineIsStillOnIsKeptForAWhile() {
		Cloud quiet = modalRow("working", "laptop", 25, 30, 1200, 200);
		when(dao.findAll()).thenReturn(List.of(quiet));
		when(modal.idle("meera-videos", WORKER_KEY)).thenReturn(false);
		service.tick();
		verify(dao, never()).closeRun(anyString(), anyString(), anyString());
		verify(modal, never()).stop(anyString(), anyString());
	}

	@Test
	void aSessionThatNeverCalledAndHasNoMachineIsClosedAsNotStarted() {
		Cloud silent = modalRow("starting", "laptop", 25, 5, 240, -1);
		when(dao.findAll()).thenReturn(List.of(silent));
		when(modal.idle("meera-videos", WORKER_KEY)).thenReturn(true);
		service.tick();
		verify(dao).closeRun(eq(MODAL_ID), eq("Modal did not start the work."), anyString());
	}

	@Test
	void stopNowSwitchesTheMachineOff() {
		savedModal(modalRow("working", "laptop", 25, 30, 600, 20));
		AiCallResultDto result = call("stop", Map.of("id", MODAL_ID));
		assertTrue(result.isOk());
		verify(modal).stop("meera-videos", WORKER_KEY);
		verify(renderDao).revokeLaptop("user", "laptop");
	}

	@Test
	void settingsChangeOnlyTheMoneyLimitAndTheVideoTick() {
		savedModal(modalRow("ready", null, 25, 0, -1, -1));
		AiCallResultDto result = call("settings", Map.of("id", MODAL_ID, "moneyMax", 5, "video", false));
		assertTrue(result.isOk());
		verify(dao).saveMoney("user", MODAL_ID, 5, false);
		verify(dao, never()).saveSettings(anyString(), anyString(), anyInt(), anyBoolean(), anyString());
	}

	@Test
	void modalIsADeviceAPlannedVideoCanBeTickedFor() {
		savedModal(modalRow("ready", "laptop", 25, 0, -1, -1));
		List<IfRenderCloudService.Device> devices = service.devices("user");
		assertEquals(1, devices.size());
		assertEquals("Modal", devices.get(0).name());
		assertTrue(devices.get(0).starts());
		assertEquals("laptop", service.deviceFor("user", MODAL_ID));
	}

	@Test
	void waitingShotsStartModalAndNeverKaggle() {
		Cloud kaggleFree = kaggleRow("ready");
		Cloud modalFree = modalRow("ready", null, 25, 0, -1, -1);
		when(dao.findAll()).thenReturn(List.of(kaggleFree, modalFree));
		when(dao.shotsWaiting(eq("user"), any())).thenReturn(4);
		service.tick();
		verify(modal).startShots(anyString(), anyString(), eq("https://wealth.example"), anyString(), eq(RenderCloudServiceImple.SHOTS_IDLE_MINUTES));
		verify(modal, never()).start(anyString(), anyString(), anyString(), anyString(), anyInt());
		verify(kaggle, never()).push(anyString(), anyString(), anyString(), anyString(), anyString());
		// The run's reason is one the table takes.
		verify(dao).openRun(MODAL_ID, "work");
	}

	@Test
	void aHardShotStartsTheLargerCardAndItsMinutesCountDouble() {
		when(dao.findAll()).thenReturn(List.of(modalRow("ready", null, 25, 0, -1, -1)));
		when(dao.shotsWaiting(eq("user"), any())).thenReturn(4);
		when(dao.hardShotsWaiting("user")).thenReturn(1);
		when(dao.openRun(anyString(), anyString(), anyInt())).thenReturn(true);
		when(modal.startShotsBig(anyString(), anyString(), anyString(), anyString(), anyInt())).thenReturn(OK);
		service.tick();
		verify(modal).startShotsBig(anyString(), anyString(), eq("https://wealth.example"), anyString(), eq(RenderCloudServiceImple.SHOTS_IDLE_MINUTES));
		verify(modal, never()).startShots(anyString(), anyString(), anyString(), anyString(), anyInt());
		verify(dao).openRun(MODAL_ID, "work", 2);
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void shotsDoNotStartModalPastItsMoneyOrWhenSwitchedOffOrAlreadyOn() {
		when(dao.shotsWaiting(eq("user"), any())).thenReturn(4);
		for (Cloud cloud : List.of(modalRow("ready", null, 25, 25 * 60, -1, -1), modalRow("problem", null, 25, 0, -1, -1), modalRow("working", "laptop", 25, 10, 600, 20))) {
			when(dao.findAll()).thenReturn(List.of(cloud));
			service.tick();
		}
		verify(modal, never()).startShots(anyString(), anyString(), anyString(), anyString(), anyInt());
	}

	@Test
	void theShotMakerSaysWhetherItMayStartAndWhatIsLeft() {
		assertNull(service.shotMaker("user"));
		savedModal(modalRow("ready", null, 25, 60, -1, -1));
		IfRenderCloudService.ShotMaker maker = service.shotMaker("user");
		assertTrue(maker.starts());
		assertEquals(100, maker.usedCents());
		assertEquals(2500, maker.maxCents());
		savedModal(modalRow("ready", null, 25, 25 * 60, -1, -1));
		assertFalse(service.shotMaker("user").starts());
		assertEquals(RenderCloudServiceImple.NOTE_MONEY, service.shotMaker("user").note());
	}

	@Test
	void anAiVideoTrialNeverGoesToModal() {
		savedModal(modalRow("ready", null, 25, 0, -1, -1));
		when(dao.trialsWaiting("user")).thenReturn(1);
		AiCallResultDto result = call("trial", Map.of());
		assertFalse(result.isOk());
		verify(modal, never()).start(anyString(), anyString(), anyString(), anyString(), anyInt());
	}
}
