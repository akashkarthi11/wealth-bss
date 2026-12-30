package com.wealth.bss.serviceimplement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.wealth.bss.common.model.dao.IfWealthRenderDao;
import com.wealth.bss.common.utils.security.LoginRateLimiter;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.model.dto.videoideas.AiCallRequestDto;
import com.wealth.common.model.dto.videoideas.AiCallResultDto;
import com.wealth.common.model.dto.videoideas.AiKeyDto;

class RenderServiceImpleTest {

	private static final String KEY = "rk_" + "a".repeat(43);
	private static final String JOB = "11111111-2222-3333-4444-555555555555";

	@TempDir
	Path dir;
	private final IfWealthRenderDao dao = mock(IfWealthRenderDao.class);
	private final LoginRateLimiter limiter = mock(LoginRateLimiter.class);
	private RenderServiceImple service;

	@BeforeEach
	void setUp() {
		when(limiter.attempt(anyString(), anyLong(), anyLong())).thenReturn(true);
		when(dao.findByHash(anyString())).thenReturn(new IfWealthRenderDao.Key("laptop", "user", "Laptop B", false, true, "admin"));
		when(dao.holds(JOB, 1, "laptop")).thenReturn(true);
		service = new RenderServiceImple(dao, mock(IfRequestContextService.class), limiter, mock(com.wealth.bss.serviceinterface.IfCharacterService.class),
				mock(com.wealth.bss.common.model.dao.IfWealthCharacterDao.class), dir.toString());
	}

	private static IfWealthRenderDao.Laptop laptopWith(String health) {
		return new IfWealthRenderDao.Laptop("laptop", "Laptop B", "abcd", null, null, null, true, health);
	}

	private AiCallResultDto call(String name, Map<String, Object> data) {
		AiCallRequestDto request = new AiCallRequestDto();
		request.setKey(KEY);
		request.setCall(name);
		request.setData(data);
		return service.call(request);
	}

	private Map<String, Object> piece(long offset, String text) {
		return Map.of("jobId", JOB, "part", 1, "offset", offset, "bytes", Base64.getEncoder().encodeToString(text.getBytes()));
	}

	@Test
	void videoProgressIsKeptBesideHealthAndSurvivesTheNextReport() {
		when(dao.findLaptops("user")).thenReturn(List.of(laptopWith("{\"os\":\"Windows\"}")));
		assertTrue(call("video-progress", Map.of("text", " 40% · scene 5 ")).isOk());
		verify(dao).saveHealth("laptop", "{\"os\":\"Windows\",\"video\":\"40% · scene 5\"}");
		when(dao.findLaptops("user")).thenReturn(List.of(laptopWith("{\"video\":\"40% · scene 5\"}")));
		assertTrue(call("health", Map.of("os", "Linux", "video", "from health")).isOk());
		verify(dao).saveHealth("laptop", "{\"os\":\"Linux\",\"video\":\"40% · scene 5\"}");
		assertTrue(call("video-progress", Map.of("text", "")).isOk());
		verify(dao).saveHealth("laptop", "{}");
	}

	@Test
	void aCutOrWrongKeyIsRefused() {
		when(dao.findByHash(anyString())).thenReturn(new IfWealthRenderDao.Key("laptop", "user", "Laptop B", true, true, "admin"));
		assertEquals("key_invalid", call("claim", Map.of()).getCode());
		verify(dao, never()).claim(anyString(), anyString());
	}

	@Test
	void piecesAreJoinedInPlaceAndAWholePartIsAccepted() throws Exception {
		assertTrue(call("chunk", piece(0, "hello ")).isOk());
		assertTrue(call("chunk", piece(6, "world")).isOk());
		// sent again, it lands on the same place
		assertTrue(call("chunk", piece(6, "world")).isOk());
		byte[] kept = Files.readAllBytes(dir.resolve(JOB).resolve("part-1.mp4"));
		assertArrayEquals("hello world".getBytes(), kept);
		String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(kept));
		assertTrue(call("part-done", Map.of("jobId", JOB, "part", 1, "sha256", sha)).isOk());
		verify(dao).sent(JOB, 1, "laptop", sha, 11L);
	}

	@Test
	void aGapAWrongPrintAndAnotherLaptopsPartAreRefused() {
		assertEquals("refused", call("chunk", piece(5, "late")).getCode());
		assertTrue(call("chunk", piece(0, "abc")).isOk());
		assertEquals("refused", call("part-done", Map.of("jobId", JOB, "part", 1, "sha256", "0".repeat(64))).getCode());
		assertEquals("refused", call("chunk", Map.of("jobId", JOB, "part", 2, "offset", 0, "bytes", "YWJj")).getCode());
		assertEquals("refused", call("chunk", Map.of("jobId", "../../etc", "part", 1, "offset", 0, "bytes", "YWJj")).getCode());
		verify(dao, never()).sent(anyString(), anyInt(), anyString(), anyString(), anyLong());
	}

	@Test
	void aJobKeepsItsSceneAndAClaimReturnsIt() {
		when(dao.insertJob("user", "Drive", 2, 3840, 4)).thenReturn(JOB);
		assertTrue(call("job-start", Map.of("title", "Drive", "scene", "<p>s</p>", "parts", 2, "width", 3840, "blur", 4)).isOk());
		when(dao.claim("user", "laptop")).thenReturn(1);
		when(dao.findOpenJob("user")).thenReturn(new IfWealthRenderDao.Job(JOB, "Drive", 2, 3840, 4));
		assertEquals("<p>s</p>", call("claim", Map.of()).getData().get("scene"));
		assertEquals("refused", call("job-start", Map.of("title", "x", "scene", "s", "parts", 40, "width", 3840, "blur", 4)).getCode());
		verify(dao).closeOpenJobs(eq("user"), eq("cancelled"));
		when(dao.findParts(JOB)).thenReturn(List.of());
		assertEquals("refused", call("fetch", Map.of("jobId", JOB, "part", 1, "offset", 0)).getCode());
	}

	@Test
	void cuttingOrRemovingHandsTheUnfinishedPartBack() {
		AiKeyDto one = new AiKeyDto();
		one.setId(JOB);
		when(dao.releaseParts(any(), eq(JOB))).thenReturn(1);
		when(dao.revokeLaptop(any(), eq(JOB))).thenReturn(true);
		assertEquals(RenderServiceImple.NOTE_CUT + RenderServiceImple.NOTE_HANDED_BACK, service.revoke(one).getNote());
		when(dao.deleteLaptop(any(), eq(JOB))).thenReturn(true);
		assertEquals(RenderServiceImple.NOTE_REMOVED + RenderServiceImple.NOTE_HANDED_BACK, service.remove(one).getNote());
		// the key is cut before the parts go back, and the row is deleted last
		var order = inOrder(dao);
		order.verify(dao).revokeLaptop(any(), eq(JOB));
		order.verify(dao).releaseParts(any(), eq(JOB));
		order.verify(dao).deleteLaptop(any(), eq(JOB));
	}
}
