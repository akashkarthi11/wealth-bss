package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthApiUsageDao;
import com.wealth.bss.common.model.entity.WealthApiUsageEntity;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.serviceinterface.IfAccountsService;
import com.wealth.bss.serviceinterface.IfAiChatService;
import com.wealth.bss.serviceinterface.IfDiscover2Service;
import com.wealth.bss.serviceinterface.IfOrderBlockService;
import com.wealth.bss.serviceinterface.IfStockAdvisorService;
import com.wealth.bss.serviceinterface.IfStockDiscoveryService;
import com.wealth.bss.serviceinterface.IfInvestmentsService;
import com.wealth.bss.serviceinterface.IfTransactionsService;
import com.wealth.bss.serviceinterface.IfRequestContextService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;
import com.wealth.common.model.dto.account.AccountDto;
import com.wealth.common.model.dto.account.AccountTotalsDto;
import com.wealth.common.model.dto.account.AccountsOverviewDto;
import com.wealth.common.model.dto.advisor.AdvisorListDto;
import com.wealth.common.model.dto.advisor.AdvisorStockDto;
import com.wealth.common.model.dto.advisor.DiscoverIdeaDto;
import com.wealth.common.model.dto.advisor.DiscoverListDto;
import com.wealth.common.model.dto.aichat.AiChatRequestDto;
import com.wealth.common.model.dto.discover2.Discover2ListDto;
import com.wealth.common.model.dto.discover2.Discover2TopDto;
import com.wealth.common.model.dto.invest.OrderBlockBoardDto;
import com.wealth.common.model.dto.invest.OrderBlockBoardRowDto;
import com.wealth.common.model.dto.invest.HoldingDto;
import com.wealth.common.model.dto.invest.InvestmentsDto;
import com.wealth.common.model.dto.invest.PriceChartDto;
import com.wealth.common.model.dto.invest.PriceChartRequestDto;
import com.wealth.common.model.dto.invest.PriceCloseDto;
import com.wealth.common.model.dto.transaction.TransactionDto;
import com.wealth.common.model.dto.transaction.TransactionPageDto;
import com.wealth.common.model.dto.transaction.TransactionPageRequestDto;

import reactor.core.publisher.Flux;

@Service
public class AiChatServiceImple implements IfAiChatService {

	private static final KarthiLogger LOGGER = new KarthiLogger(AiChatServiceImple.class);

	private final ChatClient chatClient;
	private final IfAccountsService accountsService;
	private final IfRequestContextService requestContextService;
	private final IfWealthApiUsageDao usersDao;
	private final IfTransactionsService transactionsService;
	private final IfInvestmentsService investmentsService;
	private final IfStockAdvisorService advisorService;
	private final IfStockDiscoveryService discoveryService;
	private final IfDiscover2Service discover2Service;
	private final IfOrderBlockService orderBlockService;

	public AiChatServiceImple(ChatClient.Builder chatClientBuilder, IfAccountsService accountsService, IfRequestContextService requestContextService, IfWealthApiUsageDao usersDao,
			IfTransactionsService transactionsService, IfInvestmentsService investmentsService,
			IfStockAdvisorService advisorService, IfStockDiscoveryService discoveryService, IfDiscover2Service discover2Service, IfOrderBlockService orderBlockService) {
		this.chatClient = chatClientBuilder.build();
		this.accountsService = accountsService;
		this.requestContextService = requestContextService;
		this.usersDao = usersDao;
		this.transactionsService = transactionsService;
		this.investmentsService = investmentsService;
		this.advisorService = advisorService;
		this.discoveryService = discoveryService;
		this.discover2Service = discover2Service;
		this.orderBlockService = orderBlockService;
	}

	@Override
	public String ask(AiChatRequestDto request) throws KarthiException {
		check(request);
		LOGGER.info("Start ai chat ask");
		return prompt(request).call().content();
	}

	@Override
	public Flux<String> stream(AiChatRequestDto request) throws KarthiException {
		check(request);
		LOGGER.info("Start ai chat stream");
		return prompt(request).stream().content();
	}

	// The instructions with the caller's counts and totals, the earlier messages, then the new question.
	private ChatClient.ChatClientRequestSpec prompt(AiChatRequestDto request) {
		List<Message> earlier = new ArrayList<>();
		if (request.getHistory() != null) {
			for (AiChatRequestDto.Turn turn : request.getHistory()) {
				earlier.add(WealthServiceConstants.AI_CHAT_ROLE_ASSISTANT.equals(turn.getRole()) ? new AssistantMessage(turn.getText()) : new UserMessage(turn.getText()));
			}
		}
		return chatClient.prompt().system(WealthServiceConstants.AI_CHAT_SYSTEM + figures()).messages(earlier).user(request.getPrompt().trim());
	}

	// The caller's own counts and totals; for an admin, also one line per user.
	private String figures() {
		try {
			AccountsOverviewDto overview = accountsService.overview();
			AccountTotalsDto totals = overview.getTotals();
			List<AccountDto> held = heldAccounts(overview);
			String own = String.format(WealthServiceConstants.AI_CHAT_FIGURES, count(held, WealthServiceConstants.CATEGORY_CASA), count(held, WealthServiceConstants.CATEGORY_LIABILITY),
					count(held, WealthServiceConstants.CATEGORY_INVESTMENT), rupees(totals.getCasa()), rupees(totals.getInvestment()), rupees(totals.getLiability()), rupees(totals.getNetWorth()));
			return own + (callerIsAdmin() ? allUsers() : "") + transactions() + holdings() + advisor() + discover() + discover2() + orderBlocks();
		} catch (RuntimeException ex) {
			LOGGER.warn("ai chat figures not available " + ex.getClass().getSimpleName());
			return WealthServiceConstants.AI_CHAT_NO_FIGURES;
		}
	}

	// The caller's latest transactions, in full; empty when they cannot be read.
	private String transactions() {
		try {
			TransactionPageRequestDto page = new TransactionPageRequestDto();
			page.setSize(WealthServiceConstants.AI_CHAT_TRANSACTIONS_MAX);
			TransactionPageDto result = transactionsService.list(page);
			StringBuilder lines = new StringBuilder(WealthServiceConstants.AI_CHAT_TRANSACTIONS);
			for (TransactionDto item : result.getItems()) {
				lines.append(String.format(WealthServiceConstants.AI_CHAT_TRANSACTION_LINE, item.getOccurredOn(), item.getKind(), item.getCategory(), item.getAmount(), item.getDescription(), item.getAccount()));
			}
			return lines.toString();
		} catch (RuntimeException ex) {
			LOGGER.warn("ai chat transactions not available " + ex.getClass().getSimpleName());
			return "";
		}
	}

	// The caller's holdings with the latest daily closes of each; a holding without closes is listed without them.
	private String holdings() {
		try {
			InvestmentsDto result = investmentsService.list();
			StringBuilder lines = new StringBuilder(WealthServiceConstants.AI_CHAT_HOLDINGS);
			List<HoldingDto> held = result.getHoldings() == null ? List.of() : result.getHoldings();
			for (HoldingDto holding : held.subList(0, Math.min(held.size(), WealthServiceConstants.AI_CHAT_HOLDINGS_MAX))) {
				lines.append(String.format(WealthServiceConstants.AI_CHAT_HOLDING_LINE, holding.getSymbol(), holding.getName(), holding.getQuantity(), holding.getAveragePrice(), holding.getPrice(),
						holding.getCurrentValue(), holding.getGain(), closes(holding.getSymbol())));
			}
			return lines.toString();
		} catch (RuntimeException ex) {
			LOGGER.warn("ai chat holdings not available " + ex.getClass().getSimpleName());
			return "";
		}
	}

	private String closes(String symbol) {
		try {
			PriceChartRequestDto request = new PriceChartRequestDto();
			request.setSymbol(symbol);
			PriceChartDto chart = investmentsService.priceCloses(request);
			List<PriceCloseDto> all = chart.getCloses();
			return all.subList(Math.max(0, all.size() - WealthServiceConstants.AI_CHAT_CLOSES_MAX), all.size()).stream().map(close -> String.valueOf(close.getClose())).collect(java.util.stream.Collectors.joining(","));
		} catch (RuntimeException ex) {
			return "none";
		}
	}

	// The four AI sections below are read the way their screens read them; a section the caller may not see or that fails is left out.
	private String advisor() {
		try {
			AdvisorListDto list = advisorService.list();
			StringBuilder lines = new StringBuilder(WealthServiceConstants.AI_CHAT_ADVISOR);
			for (AdvisorStockDto stock : list.getStocks()) {
				lines.append(String.format(WealthServiceConstants.AI_CHAT_ADVISOR_LINE, stock.getSymbol(), stock.getCompany(), stock.getDecision(), stock.getConfidence(), stock.getSummary(), stock.getBiggestRisk()));
			}
			return lines.toString();
		} catch (RuntimeException ex) {
			LOGGER.warn("ai chat advisor not available " + ex.getClass().getSimpleName());
			return "";
		}
	}

	private String discover() {
		try {
			DiscoverListDto list = discoveryService.list();
			StringBuilder lines = new StringBuilder(WealthServiceConstants.AI_CHAT_DISCOVER);
			for (DiscoverIdeaDto idea : list.getIdeas()) {
				lines.append(String.format(WealthServiceConstants.AI_CHAT_DISCOVER_LINE, idea.getSymbol(), idea.getCompany(), idea.getConfidence(), idea.getBuyPrice(), idea.getQuantity(), idea.getReason(), idea.getRisk()));
			}
			return lines.toString();
		} catch (RuntimeException ex) {
			LOGGER.warn("ai chat discover not available " + ex.getClass().getSimpleName());
			return "";
		}
	}

	private String discover2() {
		try {
			Discover2ListDto list = discover2Service.list();
			StringBuilder lines = new StringBuilder(WealthServiceConstants.AI_CHAT_DISCOVER2);
			List<Discover2TopDto> top = list.getTop() == null ? List.of() : list.getTop();
			for (Discover2TopDto item : top.subList(0, Math.min(top.size(), WealthServiceConstants.AI_CHAT_TOP_MAX))) {
				lines.append(String.format(WealthServiceConstants.AI_CHAT_DISCOVER2_LINE, item.getRank(), item.getSymbol(), item.getSector(), item.getPrice(), item.getFairValue(), item.getEntryPrice(), item.getScore(),
						item.isHeld(), item.getThesis(), item.getRisks(), item.getBear(), item.getBase(), item.getBull()));
			}
			return lines.toString();
		} catch (RuntimeException ex) {
			LOGGER.warn("ai chat discover 2 not available " + ex.getClass().getSimpleName());
			return "";
		}
	}

	private String orderBlocks() {
		try {
			OrderBlockBoardDto board = orderBlockService.board();
			StringBuilder lines = new StringBuilder(WealthServiceConstants.AI_CHAT_ORDER_BLOCKS);
			List<OrderBlockBoardRowDto> rows = board.getRows() == null ? List.of() : board.getRows();
			for (OrderBlockBoardRowDto row : rows.subList(0, Math.min(rows.size(), WealthServiceConstants.AI_CHAT_BOARD_MAX))) {
				lines.append(String.format(WealthServiceConstants.AI_CHAT_ORDER_BLOCK_LINE, row.getSymbol(), row.getLastPrice(), row.getChangePct(), row.getBiasDay(), row.getBias15m(), row.getLabel(), row.getScore(),
						row.getZoneType(), row.getZoneState(), row.getZoneLow(), row.getZoneHigh(), row.getSupportLow(), row.getSupportHigh(), row.getResistanceLow(), row.getResistanceHigh(), row.getAtrPct(), row.getAiVerdict(),
						row.getAiRationale()));
			}
			return lines.toString();
		} catch (RuntimeException ex) {
			LOGGER.warn("ai chat order blocks not available " + ex.getClass().getSimpleName());
			return "";
		}
	}

	private String allUsers() {
		StringBuilder lines = new StringBuilder(WealthServiceConstants.AI_CHAT_ADMIN);
		List<WealthApiUsageEntity> users = usersDao.findUsers();
		for (WealthApiUsageEntity user : users.subList(0, Math.min(users.size(), WealthServiceConstants.AI_CHAT_ADMIN_USERS_MAX))) {
			try {
				AccountsOverviewDto overview = accountsService.overviewOf(user.getUserId());
				AccountTotalsDto totals = overview.getTotals();
				List<AccountDto> held = heldAccounts(overview);
				lines.append(String.format(WealthServiceConstants.AI_CHAT_USER_LINE, user.getEmail(), count(held, WealthServiceConstants.CATEGORY_CASA),
						count(held, WealthServiceConstants.CATEGORY_LIABILITY), count(held, WealthServiceConstants.CATEGORY_INVESTMENT), rupees(totals.getCasa()),
						rupees(totals.getInvestment()), rupees(totals.getLiability()), rupees(totals.getNetWorth())));
			} catch (RuntimeException ex) {
				LOGGER.warn("ai chat figures not available for one user " + ex.getClass().getSimpleName());
			}
		}
		return lines.toString();
	}

	private boolean callerIsAdmin() {
		try {
			requestContextService.requireAdmin();
			return true;
		} catch (KarthiException ex) {
			return false;
		}
	}

	private static List<AccountDto> heldAccounts(AccountsOverviewDto overview) {
		List<AccountDto> held = new ArrayList<>();
		overview.getBanks().forEach(bank -> held.addAll(bank.getAccounts()));
		held.addAll(overview.getInvestmentAccounts());
		return held;
	}

	private static long count(List<AccountDto> accounts, String category) {
		return accounts.stream().filter(account -> category.equals(account.getCategory())).count();
	}

	private static String rupees(BigDecimal amount) {
		return amount == null ? "0" : amount.setScale(0, RoundingMode.HALF_UP).toPlainString();
	}

	private static void check(AiChatRequestDto request) {
		if (request == null || tooShortOrLong(request.getPrompt())) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		List<AiChatRequestDto.Turn> history = request.getHistory();
		if (history == null) {
			return;
		}
		if (history.size() > WealthServiceConstants.AI_CHAT_HISTORY_MAX) {
			throw new KarthiException(BaseError.INVALID_REQUEST);
		}
		for (AiChatRequestDto.Turn turn : history) {
			boolean known = turn != null && (WealthServiceConstants.AI_CHAT_ROLE_USER.equals(turn.getRole()) || WealthServiceConstants.AI_CHAT_ROLE_ASSISTANT.equals(turn.getRole()));
			if (!known || tooShortOrLong(turn.getText())) {
				throw new KarthiException(BaseError.INVALID_REQUEST);
			}
		}
	}

	private static boolean tooShortOrLong(String text) {
		return text == null || text.isBlank() || text.length() > WealthServiceConstants.AI_CHAT_PROMPT_MAX;
	}
}
