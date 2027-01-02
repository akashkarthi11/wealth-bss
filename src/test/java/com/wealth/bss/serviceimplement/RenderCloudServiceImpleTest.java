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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import com.wealth.bss.common.model.dao.IfWealthCharacterDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao;
import com.wealth.bss.common.model.dao.IfWealthRenderCloudDao.Cloud;
import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.config.KaggleClient;
import com.wealth.bss.config.ModalClient;
import com.wealth.bss.config.SettingsCipher;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfRenderCloudService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.utils.generic.RequestHeaderUtil;

class RenderCloudServiceImpleTest {

	// Made-up values; no real Kaggle key is used anywhere in the tests.
	private static final String KAGGLE_KEY = "k".repeat(28) + "wxyz";
	private static final String MINE = "11111111-1111-4111-8111-111111111111";
	private static final String FATHERS = "22222222-2222-4222-8222-222222222222";
	private static final String THIRD = "33333333-3333-4333-8333-333333333333";
	private static final KaggleClient.Result OK = new KaggleClient.Result(KaggleClient.Answer.OK, "");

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
		when(cipher.encrypt(KAGGLE_KEY)).thenReturn("locked");
		when(cipher.decrypt("locked")).thenReturn(KAGGLE_KEY);
		when(dao.openRun(anyString(), anyString())).thenReturn(true);
		when(dao.waitingFor(anyString(), any())).thenReturn(1);
		when(renderDao.insertLaptop(anyString(), anyString(), anyString(), anyString())).thenReturn("laptop");
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(OK);
		when(kaggle.check(anyString(), anyString())).thenReturn(OK);
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, modal, 100, cipher, context, "https://wealth.example", Runnable::run);
	}

	@AfterEach
	void tearDown() {
		RequestHeaderUtil.clear();
	}

	private static Cloud cloud(String state, String laptopId, long usedMinutes, long runSeconds, long silentSeconds) {
		return new Cloud(MINE, "user", "meera-k", "locked", "wxyz", 25, true, state, "", laptopId, "2027-01-01T10:00:00Z", usedMinutes, runSeconds, silentSeconds, "Me");
	}

	private static Cloud fathers(String state, String laptopId, long usedMinutes, long runSeconds, long silentSeconds) {
		return new Cloud(FATHERS, "user", "gopal-k", "locked", "wxyz", 25, true, state, "", laptopId, "2027-01-01T11:00:00Z", usedMinutes, runSeconds, silentSeconds, "Father");
	}

	// What the signed-in user has saved.
	private void saved(Cloud... clouds) {
		when(dao.findByUser("user")).thenReturn(List.of(clouds));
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
	private static Map<String, Object> shown(AiCallResultDto result) {
		return (Map<String, Object>) result.getData().get("cloud");
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> list(AiCallResultDto result) {
		return (List<Map<String, Object>>) result.getData().get("clouds");
	}

	private void neverSaved() {
		verify(dao, never()).insert(anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean(), anyString());
		verify(dao, never()).replace(anyString(), anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean(), anyString());
	}

	@Test
	void everyCallNeedsTheVideoIdeasMenu() {
		doThrow(new KarthiException(BaseError.INVALID_REQUEST)).when(context).requireMenu(WealthServiceConstants.MENU_VIDEO_IDEAS);
		try {
			call("view", Map.of());
			assertTrue(false, "the call went through");
		} catch (KarthiException e) {
			verify(dao, never()).findByUser(anyString());
		}
	}

	@Test
	void theViewNeverCarriesTheKey() {
		saved(cloud("ready", null, 90, -1, -1));
		AiCallResultDto result = call("view", Map.of());
		assertTrue(result.isOk());
		assertEquals("meera-k", shown(result).get("account"));
		assertEquals("wxyz", shown(result).get("hint"));
		assertEquals(90L, shown(result).get("usedMinutes"));
		assertFalse(result.getData().toString().contains("locked"));
		assertFalse(result.getData().toString().contains(KAGGLE_KEY));
	}

	@Test
	void theViewListsEveryAccountWithItsPerson() {
		saved(cloud("ready", null, 90, -1, -1), fathers("working", "laptop-2", 10, 300, 20));
		AiCallResultDto result = call("view", Map.of());
		assertEquals(2, list(result).size());
		assertEquals(MINE, list(result).get(0).get("id"));
		assertEquals("Me", list(result).get(0).get("person"));
		assertEquals("Father", list(result).get(1).get("person"));
		assertEquals("gopal-k", list(result).get(1).get("account"));
		assertEquals("working", list(result).get(1).get("state"));
		assertEquals(RenderCloudServiceImple.MOST, result.getData().get("most"));
		assertEquals(MINE, shown(result).get("id"));
	}

	@Test
	void aUserWithNoKeySeesAnEmptyBox() {
		AiCallResultDto result = call("view", Map.of());
		assertTrue(result.isOk());
		assertNull(shown(result));
		assertTrue(list(result).isEmpty());
		assertEquals(30, result.getData().get("hoursLimit"));
	}

	@Test
	void aKeyKaggleAcceptsIsSavedLockedWithItsLastFourLetters() {
		AiCallResultDto result = call("save", Map.of("account", " meera-k ", "key", KAGGLE_KEY, "hoursMax", 99, "video", true));
		assertTrue(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_SAVED, result.getNote());
		verify(dao).insert("user", "meera-k", "locked", "wxyz", 30, true, RenderCloudServiceImple.PERSON_DEFAULT);
	}

	@Test
	void aSecondPersonsAccountIsAddedBesideTheFirst() {
		saved(cloud("ready", null, 0, -1, -1));
		AiCallResultDto result = call("save", Map.of("account", "gopal-k", "key", KAGGLE_KEY, "person", " Father "));
		assertTrue(result.isOk());
		verify(kaggle).check("gopal-k", KAGGLE_KEY);
		verify(dao).insert("user", "gopal-k", "locked", "wxyz", 25, true, "Father");
		verify(dao, never()).replace(anyString(), anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean(), anyString());
	}

	@Test
	void theSameAccountPutInAgainReplacesItsKeyAndKeepsItsPerson() {
		saved(cloud("ready", null, 0, -1, -1), fathers("ready", null, 0, -1, -1));
		assertTrue(call("save", Map.of("account", "GOPAL-K", "key", KAGGLE_KEY, "hoursMax", 12)).isOk());
		verify(dao).replace("user", FATHERS, "GOPAL-K", "locked", "wxyz", 12, true, "Father");
		verify(dao, never()).insert(anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean(), anyString());
	}

	@Test
	void aNamedRowCanTakeAnotherAccountOfItsPerson() {
		saved(cloud("ready", null, 0, -1, -1), fathers("ready", null, 0, -1, -1));
		assertTrue(call("save", Map.of("id", FATHERS, "account", "gopal-new", "key", KAGGLE_KEY, "person", "Father")).isOk());
		verify(dao).replace("user", FATHERS, "gopal-new", "locked", "wxyz", 25, true, "Father");
	}

	@Test
	void theScreenBeforeSeveralAccountsStillReplacesTheOnlyKey() {
		saved(cloud("ready", null, 0, -1, -1));
		assertTrue(call("save", Map.of("account", "meera-new", "key", KAGGLE_KEY)).isOk());
		verify(dao).replace("user", MINE, "meera-new", "locked", "wxyz", 25, true, "Me");
	}

	@Test
	void twoRowsNeverCarryTheSameAccountOrTheSamePerson() {
		saved(cloud("ready", null, 0, -1, -1), fathers("ready", null, 0, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_ACCOUNT_TWICE, call("save", Map.of("id", FATHERS, "account", "Meera-K", "key", KAGGLE_KEY, "person", "Father")).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_PERSON_TWICE, call("save", Map.of("account", "third-one", "key", KAGGLE_KEY, "person", "father")).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_PERSON_TWICE, call("save", Map.of("account", "third-one", "key", KAGGLE_KEY)).getNote());
		verify(kaggle, never()).check(anyString(), anyString());
		neverSaved();
	}

	@Test
	void noMoreAccountsThanTheMost() {
		Cloud third = new Cloud(THIRD, "user", "lakshmi-k", "locked", "wxyz", 25, true, "ready", "", null, "", 0, -1, -1, "Mother");
		saved(cloud("ready", null, 0, -1, -1), fathers("ready", null, 0, -1, -1), third);
		assertEquals(RenderCloudServiceImple.NOTE_MOST, call("save", Map.of("account", "fourth-one", "key", KAGGLE_KEY, "person", "Brother")).getNote());
		verify(kaggle, never()).check(anyString(), anyString());
		neverSaved();
	}

	@Test
	void aPersonsNameIsShortAndPlain() {
		assertEquals(RenderCloudServiceImple.NOTE_PERSON, call("save", Map.of("account", "gopal-k", "key", KAGGLE_KEY, "person", "x".repeat(31))).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_PERSON, call("save", Map.of("account", "gopal-k", "key", KAGGLE_KEY, "person", "<b>Father</b>")).getNote());
		neverSaved();
		assertTrue(call("save", Map.of("account", "gopal-k", "key", KAGGLE_KEY, "person", "அப்பா")).isOk());
		verify(dao).insert("user", "gopal-k", "locked", "wxyz", 25, true, "அப்பா");
	}

	@Test
	void aRowAddedAtTheSameMomentIsRefusedPlainly() {
		doThrow(new DuplicateKeyException("made-up")).when(dao).insert(anyString(), anyString(), anyString(), anyString(), anyInt(), anyBoolean(), anyString());
		AiCallResultDto result = call("save", Map.of("account", "gopal-k", "key", KAGGLE_KEY, "person", "Father"));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_TWICE, result.getNote());
	}

	@Test
	void theAccountIsKeptUnderTheNameKaggleGivesForTheKey() {
		// a new-style key is accepted with any name: the typed one is only a guess
		when(kaggle.owner("my-account", KAGGLE_KEY)).thenReturn("Meera-K");
		AiCallResultDto result = call("save", Map.of("account", "my-account", "key", KAGGLE_KEY));
		assertTrue(result.isOk());
		assertEquals(String.format(RenderCloudServiceImple.NOTE_SAVED_AS, "Meera-K"), result.getNote());
		verify(dao).insert("user", "Meera-K", "locked", "wxyz", 25, true, "Me");
		// Kaggle says nothing, or something that is no user name: the typed name stays
		when(kaggle.owner("gopal-k", KAGGLE_KEY)).thenReturn("<html>");
		assertEquals(RenderCloudServiceImple.NOTE_SAVED, call("save", Map.of("account", "gopal-k", "key", KAGGLE_KEY, "person", "Father")).getNote());
		verify(dao).insert("user", "gopal-k", "locked", "wxyz", 25, true, "Father");
	}

	@Test
	void aKeyOfAnAccountAlreadyAddedIsNotSavedUnderAnotherName() {
		saved(cloud("ready", null, 0, -1, -1));
		when(kaggle.owner("some-name", KAGGLE_KEY)).thenReturn("meera-k");
		AiCallResultDto result = call("save", Map.of("account", "some-name", "key", KAGGLE_KEY, "person", "Father"));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_ACCOUNT_TWICE, result.getNote());
		neverSaved();
	}

	@Test
	void aStartUsesTheNameKaggleGivesAndPutsTheSavedOneRight() {
		saved(cloud("ready", null, 0, -1, -1));
		when(kaggle.owner("meera-k", KAGGLE_KEY)).thenReturn("meera-real");
		assertTrue(call("test", Map.of()).isOk());
		verify(dao).saveAccount(MINE, "meera-real");
		verify(kaggle).push(eq("meera-real"), eq(KAGGLE_KEY), anyString(), anyString(), anyString());
		verify(kaggle, never()).push(eq("meera-k"), anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void aStartKeepsTheSavedNameWhenKaggleDoesNotSayWhoseTheKeyIs() {
		saved(cloud("ready", null, 0, -1, -1));
		when(kaggle.owner("meera-k", KAGGLE_KEY)).thenReturn("");
		assertTrue(call("test", Map.of()).isOk());
		verify(dao, never()).saveAccount(anyString(), anyString());
		verify(kaggle).push(eq("meera-k"), eq(KAGGLE_KEY), anyString(), anyString(), anyString());
	}

	@Test
	void aKeyKaggleRefusesIsNotSaved() {
		when(kaggle.check("meera-k", KAGGLE_KEY)).thenReturn(new KaggleClient.Result(KaggleClient.Answer.KEY_REFUSED, ""));
		AiCallResultDto result = call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_KEY_REFUSED, result.getNote());
		neverSaved();
	}

	@Test
	void aBadNameOrKeyNeverReachesKaggle() {
		assertEquals(RenderCloudServiceImple.NOTE_FIELDS, call("save", Map.of("account", "a b", "key", KAGGLE_KEY)).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_FIELDS, call("save", Map.of("account", "meera-k", "key", "short")).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_FIELDS, call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY + " extra words")).getNote());
		verify(kaggle, never()).check(anyString(), anyString());
	}

	@Test
	void noKeyIsSavedWhenTheServerCannotLockIt() {
		when(cipher.isConfigured()).thenReturn(false);
		AiCallResultDto result = call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_LOCK, result.getNote());
		verify(kaggle, never()).check(anyString(), anyString());
		neverSaved();
	}

	@Test
	void theKeyCannotBeReplacedWhileKaggleWorks() {
		saved(cloud("working", "laptop", 0, 600, 20));
		assertEquals(RenderCloudServiceImple.NOTE_BUSY, call("save", Map.of("account", "meera-k", "key", KAGGLE_KEY)).getNote());
		verify(kaggle, never()).check(anyString(), anyString());
	}

	@Test
	void aTestStartsKaggleWithAFreshRenderKeyThatIsStoredOnlyAsAHash() {
		saved(cloud("ready", null, 0, -1, -1));
		AiCallResultDto result = call("test", Map.of());
		assertTrue(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_STARTED, result.getNote());
		ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class), script = ArgumentCaptor.forClass(String.class);
		verify(dao).openRun(MINE, "test");
		verify(renderDao).insertLaptop(eq("user"), eq("Kaggle · Me"), hash.capture(), anyString());
		verify(dao).saveLaptop(MINE, "laptop");
		verify(kaggle).push(eq("meera-k"), eq(KAGGLE_KEY), eq(RenderCloudServiceImple.SLUG), anyString(), script.capture());
		verify(dao).saveState(MINE, "starting", "");
		java.util.regex.Matcher key = java.util.regex.Pattern.compile("RENDER_KEY=\"(rk_[A-Za-z0-9_-]{43})\"").matcher(script.getValue());
		assertTrue(key.find());
		assertEquals(SmsServiceImple.hashOf(key.group(1)), hash.getValue());
		assertTrue(script.getValue().contains("SITE = \"https://wealth.example\""));
		assertTrue(script.getValue().contains("work --until-idle 10"));
		assertFalse(script.getValue().contains("@@"));
		assertFalse(script.getValue().contains(KAGGLE_KEY));
	}

	@Test
	void withSeveralAccountsACallSaysWhichOne() {
		saved(cloud("ready", null, 0, -1, -1), fathers("ready", null, 0, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_WHICH, call("test", Map.of()).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_WHICH, call("stop", Map.of()).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_WHICH, call("remove", Map.of()).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_WHICH, call("settings", Map.of("hoursMax", 5)).getNote());
		verify(dao, never()).openRun(anyString(), anyString());
		verify(dao, never()).delete(anyString(), anyString());
		assertTrue(call("test", Map.of("id", FATHERS)).isOk());
		verify(dao).openRun(FATHERS, "test");
		verify(renderDao).insertLaptop(eq("user"), eq("Kaggle · Father"), anyString(), anyString());
		verify(kaggle).push(eq("gopal-k"), eq(KAGGLE_KEY), anyString(), anyString(), anyString());
	}

	@Test
	void anIdThatIsNotTheUsersOwnFindsNothing() {
		saved(cloud("ready", null, 0, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_WHICH, call("test", Map.of("id", THIRD)).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_WHICH, call("remove", Map.of("id", "1' OR '1'='1")).getNote());
		assertEquals(RenderCloudServiceImple.NOTE_WHICH, call("save", Map.of("id", THIRD, "account", "meera-k", "key", KAGGLE_KEY)).getNote());
		verify(dao).findOne("user", THIRD);
		verify(dao, never()).findOne("user", "1' OR '1'='1");
		verify(dao, never()).openRun(anyString(), anyString());
		verify(dao, never()).delete(anyString(), anyString());
	}

	@Test
	void theSecondSessionReusesTheLaptopRowWithANewKey() {
		saved(cloud("ready", "laptop", 0, -1, -1));
		when(dao.newKey(eq("user"), eq("laptop"), eq("Kaggle · Me"), anyString(), anyString())).thenReturn(true);
		assertTrue(call("test", Map.of()).isOk());
		verify(renderDao, never()).insertLaptop(anyString(), anyString(), anyString(), anyString());
		verify(dao, never()).saveLaptop(anyString(), anyString());
	}

	@Test
	void aStartKaggleRefusesCutsTheNewKeyAndClosesTheSession() {
		saved(cloud("ready", null, 0, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Result(KaggleClient.Answer.REFUSED, "GPU quota used"));
		AiCallResultDto result = call("test", Map.of());
		assertFalse(result.isOk());
		assertEquals("Kaggle refused: GPU quota used", result.getNote());
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(dao).closeRun(MINE, "Kaggle refused: GPU quota used", "");
		verify(dao).saveState(MINE, "ready", "Kaggle refused: GPU quota used");
	}

	@Test
	void aRefusedKeyAtStartNeedsTheOwner() {
		saved(cloud("ready", null, 0, -1, -1));
		when(kaggle.push(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Result(KaggleClient.Answer.KEY_REFUSED, ""));
		assertFalse(call("test", Map.of()).isOk());
		verify(dao).saveState(MINE, "problem", RenderCloudServiceImple.NOTE_KEY_REFUSED);
	}

	@Test
	void nothingStartsWhenTheWeekIsUsedUpOrASessionIsOpen() {
		saved(cloud("ready", null, 25 * 60, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_HOURS, call("test", Map.of()).getNote());
		saved(cloud("working", "laptop", 0, 300, 10));
		assertEquals(RenderCloudServiceImple.NOTE_RUNNING, call("test", Map.of()).getNote());
		verify(kaggle, never()).push(anyString(), anyString(), anyString(), anyString(), anyString());
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void aSavedKeyTheServerCannotReadAsksForItAgain() {
		saved(cloud("ready", null, 0, -1, -1));
		when(cipher.decrypt("locked")).thenReturn(null);
		assertEquals(RenderCloudServiceImple.NOTE_UNREADABLE, call("test", Map.of()).getNote());
		verify(dao).saveState(MINE, "problem", RenderCloudServiceImple.NOTE_UNREADABLE);
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void stopCutsTheKeyGivesThePartBackAndSaysTheOwnerStoppedIt() {
		saved(cloud("working", "laptop", 40, 2400, 20));
		when(dao.laptopHealth("laptop")).thenReturn("{\"gpu\":\"Tesla T4\"}");
		AiCallResultDto result = call("stop", Map.of());
		assertTrue(result.isOk());
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(renderDao).releaseParts("user", "laptop");
		verify(characterDao).release("user", "laptop");
		verify(dao).closeRun(MINE, RenderCloudServiceImple.ENDED_BY_OWNER, "Tesla T4");
		verify(dao).saveState(MINE, "ready", "");
	}

	@Test
	void stoppingOneAccountLeavesTheOtherWorking() {
		saved(cloud("working", "laptop", 40, 2400, 20), fathers("working", "laptop-2", 10, 900, 15));
		assertTrue(call("stop", Map.of("id", MINE)).isOk());
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(renderDao, never()).revokeLaptop("user", "laptop-2");
		verify(dao, never()).closeRun(eq(FATHERS), anyString(), anyString());
	}

	@Test
	void stopWithNothingRunningChangesNothing() {
		saved(cloud("ready", "laptop", 0, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_NOT_RUNNING, call("stop", Map.of()).getNote());
		verify(renderDao, never()).revokeLaptop(anyString(), anyString());
	}

	@Test
	void removeEndsTheSessionAndDeletesOnlyThatKeyAndItsLaptopRow() {
		saved(cloud("ready", "laptop", 0, -1, -1), fathers("working", "laptop-2", 0, 300, 10));
		assertTrue(call("remove", Map.of("id", FATHERS)).isOk());
		verify(renderDao).revokeLaptop("user", "laptop-2");
		verify(renderDao).deleteLaptop("user", "laptop-2");
		verify(dao).delete("user", FATHERS);
		verify(renderDao, never()).deleteLaptop("user", "laptop");
		verify(dao, never()).delete("user", MINE);
	}

	@Test
	void settingsKeepTheHoursInsideTheLimitAndCanRenameThePerson() {
		assertEquals(RenderCloudServiceImple.NOTE_NO_KEY, call("settings", Map.of("hoursMax", 12)).getNote());
		saved(cloud("ready", null, 0, -1, -1), fathers("ready", null, 0, -1, -1));
		assertTrue(call("settings", Map.of("id", MINE, "hoursMax", 0, "video", false)).isOk());
		verify(dao).saveSettings("user", MINE, 1, false, "Me");
		assertTrue(call("settings", Map.of("id", FATHERS, "hoursMax", 20, "person", "Appa")).isOk());
		verify(dao).saveSettings("user", FATHERS, 20, true, "Appa");
		assertEquals(RenderCloudServiceImple.NOTE_PERSON_TWICE, call("settings", Map.of("id", FATHERS, "hoursMax", 20, "person", "me")).getNote());
		verify(dao, times(2)).saveSettings(anyString(), anyString(), anyInt(), anyBoolean(), anyString());
	}

	@Test
	void theTimedCheckStartsKaggleOnlyWhenAPartHasWaited() {
		when(dao.findAll()).thenReturn(List.of(cloud("ready", null, 0, -1, -1)));
		service.tick();
		verify(dao, never()).openRun(anyString(), anyString());
		when(dao.waiting("user")).thenReturn(2);
		service.tick();
		verify(dao).openRun(MINE, "work");
	}

	@Test
	void anAccountIsNotStartedForPartsItMayNotTake() {
		when(dao.findAll()).thenReturn(List.of(cloud("ready", "laptop", 0, -1, -1), fathers("ready", null, 20, -1, -1)));
		when(dao.waiting("user")).thenReturn(1);
		// the waiting part is ticked for other devices
		when(dao.waitingFor(anyString(), any())).thenReturn(0);
		service.tick();
		verify(dao, never()).openRun(anyString(), anyString());
		// ticked for the second account only: the first, less used one is passed over
		when(dao.waitingFor("user", null)).thenReturn(1);
		service.tick();
		verify(dao).openRun(FATHERS, "work");
		verify(dao, never()).openRun(eq(MINE), anyString());
	}

	@Test
	void theAccountsAreDevicesAPlannedVideoCanBeTickedFor() {
		Cloud used = new Cloud(THIRD, "user", "ravi-k", "locked", "wxyz", 25, true, "ready", "", null, "", 25 * 60, -1, -1, "Ravi");
		saved(cloud("working", "laptop", 0, 600, 20), fathers("ready", null, 0, -1, -1), used);
		// a running session is its laptop row; one never started is the account itself; a used-up week cannot start
		assertEquals(List.of(new IfRenderCloudService.Device("laptop", "Kaggle · Me", true, true), new IfRenderCloudService.Device(FATHERS, "Kaggle · Father", false, true),
				new IfRenderCloudService.Device(THIRD, "Kaggle · Ravi", false, false)), service.devices("user"));
	}

	@Test
	void anAccountNeverStartedGetsACutLaptopRowWhenItIsTicked() {
		saved(cloud("ready", "laptop", 0, -1, -1), fathers("ready", null, 0, -1, -1));
		assertEquals("laptop", service.deviceFor("user", "laptop"));
		assertEquals("laptop", service.deviceFor("user", MINE));
		verify(renderDao, never()).insertLaptop(anyString(), anyString(), anyString(), anyString());
		when(renderDao.insertLaptop(eq("user"), eq("Kaggle · Father"), anyString(), anyString())).thenReturn("laptop-2");
		assertEquals("laptop-2", service.deviceFor("user", FATHERS));
		// nobody holds its key, and it is cut until a session starts
		verify(renderDao).revokeLaptop("user", "laptop-2");
		verify(dao).saveLaptop(FATHERS, "laptop-2");
		assertNull(service.deviceFor("user", "not-mine"));
	}

	@Test
	void oneWaitingPartStartsOnlyTheLeastUsedAccount() {
		when(dao.findAll()).thenReturn(List.of(cloud("ready", null, 300, -1, -1), fathers("ready", null, 20, -1, -1)));
		when(dao.waiting("user")).thenReturn(1);
		service.tick();
		verify(dao).openRun(FATHERS, "work");
		verify(dao, never()).openRun(eq(MINE), anyString());
	}

	@Test
	void severalWaitingPartsAreSplitBetweenTheAccounts() {
		when(dao.findAll()).thenReturn(List.of(cloud("ready", null, 300, -1, -1), fathers("ready", null, 20, -1, -1)));
		when(dao.waiting("user")).thenReturn(5);
		service.tick();
		verify(dao).openRun(FATHERS, "work");
		verify(dao).openRun(MINE, "work");
	}

	@Test
	void aSessionStillStartingOrWaitingForAPartTakesTheWaitingPart() {
		when(dao.waiting("user")).thenReturn(1);
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 120, -1), fathers("ready", null, 0, -1, -1)));
		service.tick();
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 600, 20), fathers("ready", null, 0, -1, -1)));
		service.tick();
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void aBusySessionLetsTheSecondAccountTakeTheNextWaitingPart() {
		when(dao.waiting("user")).thenReturn(1);
		when(dao.workingOn("laptop")).thenReturn(new IfWealthRenderCloudDao.Work("Made-up video", 1, 8));
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 600, 20), fathers("ready", null, 0, -1, -1)));
		service.tick();
		verify(dao).openRun(FATHERS, "work");
	}

	@Test
	void whenKaggleRefusesOneAccountTheNextOneIsTried() {
		when(dao.findAll()).thenReturn(List.of(cloud("ready", null, 0, -1, -1), fathers("ready", null, 50, -1, -1)));
		when(dao.waiting("user")).thenReturn(1);
		when(kaggle.push(eq("meera-k"), anyString(), anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Result(KaggleClient.Answer.REFUSED, "GPU quota used"));
		service.tick();
		verify(dao).closeRun(MINE, "Kaggle refused: GPU quota used", "");
		verify(dao).saveState(FATHERS, "starting", "");
	}

	@Test
	void theTimedCheckLeavesAUserAloneWhenVideoIsOffTheWeekIsUsedOrTheKeyHasAProblem() {
		when(dao.waiting("user")).thenReturn(2);
		Cloud off = new Cloud(THIRD, "user", "meera-k", "locked", "wxyz", 25, false, "ready", "", null, "", 0, -1, -1, "Me");
		when(dao.findAll()).thenReturn(List.of(off, cloud("ready", null, 25 * 60, -1, -1), cloud("problem", null, 0, -1, -1)));
		service.tick();
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void aSessionThatCallsInIsShownAsWorking() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 240, 30)));
		service.tick();
		verify(dao).saveState(MINE, "working", "");
		verify(kaggle, never()).status(anyString(), anyString(), anyString());
	}

	@Test
	void aNewSessionIsGivenTimeToStart() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 600, -1)));
		service.tick();
		verify(dao, never()).closeRun(anyString(), anyString(), anyString());
		verify(kaggle, never()).status(anyString(), anyString(), anyString());
	}

	@Test
	void aSessionThatNeverCalledIsClosedWithKagglesReason() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 1300, -1)));
		when(kaggle.status("meera-k", KAGGLE_KEY, RenderCloudServiceImple.SLUG)).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "error", "No GPU left this week"));
		service.tick();
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(dao).closeRun(MINE, RenderCloudServiceImple.NOTE_NOT_STARTED + " Kaggle says: error, No GPU left this week.", "");
		verify(dao).saveState(MINE, "ready", RenderCloudServiceImple.NOTE_NOT_STARTED + " Kaggle says: error, No GPU left this week.");
	}

	@Test
	void aSessionThatNeverCalledIsClosedWithTheScriptsLastLines() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 1300, -1)));
		when(kaggle.status("meera-k", KAGGLE_KEY, RenderCloudServiceImple.SLUG)).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "complete", ""));
		when(kaggle.log("meera-k", KAGGLE_KEY, RenderCloudServiceImple.SLUG)).thenReturn("The trial stopped: curl failed " + "x".repeat(400));
		service.tick();
		ArgumentCaptor<String> note = ArgumentCaptor.forClass(String.class);
		verify(dao).saveState(eq(MINE), eq("ready"), note.capture());
		assertTrue(note.getValue().startsWith(RenderCloudServiceImple.NOTE_NOT_STARTED + " Kaggle says: complete. Its last lines: The trial stopped: curl failed"));
		assertEquals(300, note.getValue().length());
	}

	@Test
	void aSessionKaggleKeepsInItsQueueWaitsLongerAndSaysSo() {
		when(kaggle.status("meera-k", KAGGLE_KEY, RenderCloudServiceImple.SLUG)).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "queued", ""));
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 1300, -1)));
		service.tick();
		verify(dao).saveState(MINE, "starting", RenderCloudServiceImple.NOTE_QUEUED);
		verify(dao, never()).closeRun(anyString(), anyString(), anyString());
		verify(renderDao, never()).revokeLaptop(anyString(), anyString());
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 5500, -1)));
		service.tick();
		verify(dao).closeRun(MINE, RenderCloudServiceImple.NOTE_NOT_STARTED + " Kaggle says: queued.", "");
	}

	@Test
	void aFinishedSessionIsClosedWithoutAComplaint() {
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 3000, 200)));
		when(kaggle.status(anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "complete", ""));
		service.tick();
		verify(dao).closeRun(MINE, "done", "");
		verify(dao).saveState(MINE, "ready", "");
	}

	@Test
	void aQuietSessionKaggleStillRunsIsKeptUntilTheSilenceLimit() {
		when(kaggle.status(anyString(), anyString(), anyString())).thenReturn(new KaggleClient.Status(KaggleClient.Answer.OK, "running", ""));
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 3000, 200)));
		service.tick();
		verify(dao, never()).closeRun(anyString(), anyString(), anyString());
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 3000, 901)));
		service.tick();
		verify(dao).closeRun(MINE, RenderCloudServiceImple.NOTE_SILENT + " Kaggle says: running.", "");
	}

	@Test
	void anOpenSessionIsEndedWhenTheWeekIsUsedUp() {
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 25 * 60, 3000, 20)));
		service.tick();
		verify(renderDao).revokeLaptop("user", "laptop");
		verify(dao).closeRun(MINE, RenderCloudServiceImple.NOTE_HOURS, "");
		verify(dao).saveState(MINE, "ready", RenderCloudServiceImple.NOTE_HOURS);
	}

	@Test
	void oneUsersFaultDoesNotStopTheCheckForTheNext() {
		Cloud other = new Cloud(THIRD, "user-2", "ravi-s", "locked", "wxyz", 25, true, "ready", "", null, "", 0, -1, -1, "Me");
		when(dao.findAll()).thenReturn(List.of(cloud("ready", null, 0, -1, -1), other));
		when(dao.waiting("user")).thenThrow(new IllegalStateException("made-up fault"));
		when(dao.waiting("user-2")).thenReturn(1);
		service.tick();
		verify(dao).openRun(THIRD, "work");
	}

	@Test
	void oneAccountsFaultDoesNotStopTheUsersOtherAccount() {
		when(dao.findAll()).thenReturn(List.of(cloud("starting", "laptop", 0, 240, 30), fathers("ready", null, 0, -1, -1)));
		doThrow(new IllegalStateException("made-up fault")).when(dao).saveState(MINE, "working", "");
		when(dao.waiting("user")).thenReturn(2);
		service.tick();
		verify(dao).openRun(FATHERS, "work");
	}

	@Test
	void anAddressThatIsNotAPlainHttpsSiteFallsBackToTheLiveSite() {
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, modal, 100, cipher, context, "http://bad.example/\"; rm", Runnable::run);
		saved(cloud("ready", null, 0, -1, -1));
		call("test", new LinkedHashMap<>());
		ArgumentCaptor<String> script = ArgumentCaptor.forClass(String.class);
		verify(kaggle).push(anyString(), anyString(), anyString(), anyString(), script.capture());
		assertTrue(script.getValue().contains("SITE = \"" + RenderCloudServiceImple.DEFAULT_SITE + "\""));
	}

	@Test
	void anAiTrialStartsTheLeastUsedFreeAccountWithTheTrialScript() {
		saved(cloud("ready", null, 50, -1, -1), fathers("ready", null, 10, -1, -1));
		when(dao.trialsWaiting("user")).thenReturn(1);
		AiCallResultDto result = call("trial", Map.of("model", 3));
		assertTrue(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_TRIAL_STARTED, result.getNote());
		ArgumentCaptor<String> script = ArgumentCaptor.forClass(String.class);
		verify(dao).openRun(FATHERS, "test");
		verify(dao).setDesign("laptop", true);
		verify(kaggle).push(eq("gopal-k"), eq(KAGGLE_KEY), eq(RenderCloudServiceImple.SLUG), anyString(), script.capture());
		assertTrue(script.getValue().contains("Wealth AI video trial"));
		assertTrue(script.getValue().contains("CHOSEN = \"3\""));
		assertTrue(script.getValue().contains("SITE = \"https://wealth.example\""));
		assertTrue(java.util.regex.Pattern.compile("RENDER_KEY=\"rk_[A-Za-z0-9_-]{43}\"").matcher(script.getValue()).find());
		assertTrue(script.getValue().contains("farm(\"trial next\""));
		assertFalse(script.getValue().contains("work --until-idle"));
		assertFalse(script.getValue().contains("@@"));
		assertFalse(script.getValue().contains(KAGGLE_KEY));
	}

	@Test
	void anAiTrialNeedsOneOfTheModelsChosen() {
		saved(cloud("ready", null, 0, -1, -1));
		when(dao.trialsWaiting("user")).thenReturn(1);
		for (Map<String, Object> data : List.<Map<String, Object>>of(Map.of(), Map.of("model", 0), Map.of("model", 4), Map.of("model", "all"))) {
			AiCallResultDto result = call("trial", data);
			assertFalse(result.isOk());
			assertEquals(RenderCloudServiceImple.NOTE_WHICH_MODEL, result.getNote());
		}
		verify(kaggle, never()).push(anyString(), anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void anAiTrialCanBeSentToTheAccountNamed() {
		saved(cloud("ready", null, 50, -1, -1), fathers("ready", null, 10, -1, -1));
		when(dao.trialsWaiting("user")).thenReturn(1);
		assertTrue(call("trial", Map.of("id", MINE, "model", 1)).isOk());
		verify(dao).openRun(MINE, "test");
		verify(dao, never()).openRun(eq(FATHERS), anyString());
	}

	@Test
	void noAiTrialStartsWhenNoneIsWaiting() {
		saved(cloud("ready", null, 0, -1, -1));
		AiCallResultDto result = call("trial", Map.of("model", 3));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_NO_TRIAL, result.getNote());
		verify(kaggle, never()).push(anyString(), anyString(), anyString(), anyString(), anyString());
	}

	@Test
	void noAiTrialStartsWithoutAFreeAccount() {
		when(dao.trialsWaiting("user")).thenReturn(1);
		assertEquals(RenderCloudServiceImple.NOTE_NO_KEY, call("trial", Map.of("model", 3)).getNote());
		saved(cloud("working", "laptop", 0, 600, 20), fathers("problem", null, 0, -1, -1));
		AiCallResultDto result = call("trial", Map.of("model", 3));
		assertFalse(result.isOk());
		assertEquals(RenderCloudServiceImple.NOTE_NONE_FREE, result.getNote());
		saved(cloud("ready", null, 25 * 60, -1, -1));
		assertEquals(RenderCloudServiceImple.NOTE_NONE_FREE, call("trial", Map.of("model", 3)).getNote());
		verify(dao, never()).openRun(anyString(), anyString());
	}

	@Test
	void aRenderSessionMayNotTakeCharacterWork() {
		saved(cloud("ready", null, 0, -1, -1));
		call("test", Map.of());
		verify(dao).setDesign("laptop", false);
		verify(dao, never()).setDesign("laptop", true);
	}

	@Test
	void anEndedSessionClosesItsUnfinishedTrialAndMayNoLongerTakeCharacterWork() {
		saved(cloud("working", "laptop", 40, 2400, 20));
		assertTrue(call("stop", Map.of()).isOk());
		verify(dao).setDesign("laptop", false);
		verify(dao).closeHeldTrial("laptop", RenderCloudServiceImple.NOTE_TRIAL_CUT);
	}

	@Test
	void aSessionMakingAnAiTrialIsNotCountedForAWaitingPart() {
		when(dao.waiting("user")).thenReturn(1);
		when(dao.trialHeld("laptop")).thenReturn(true);
		when(dao.findAll()).thenReturn(List.of(cloud("working", "laptop", 0, 600, 20), fathers("ready", null, 0, -1, -1)));
		service.tick();
		verify(dao).openRun(FATHERS, "work");
	}

	@Test
	void anUnknownCallIsRefused() {
		assertFalse(call("anything", Map.of()).isOk());
		verify(dao, never()).findByUser(any());
	}

	@Test
	void aCheckStillRunningIsNotStartedTwiceAndTheNextOneRunsAfterIt() {
		List<Runnable> queued = new ArrayList<>();
		service = new RenderCloudServiceImple(dao, renderDao, characterDao, kaggle, modal, 100, cipher, context, "https://wealth.example", queued::add);
		when(dao.findAll()).thenReturn(List.of());
		service.tick();
		service.tick();
		assertEquals(1, queued.size());
		queued.remove(0).run();
		service.tick();
		assertEquals(1, queued.size());
		queued.remove(0).run();
		verify(dao, times(2)).findAll();
	}

	@Test
	void aFaultWhileReadingTheKeysLeavesTheNextCheckFree() {
		when(dao.findAll()).thenThrow(new IllegalStateException("made-up fault")).thenReturn(List.of());
		service.tick();
		service.tick();
		verify(dao, times(2)).findAll();
	}
}
