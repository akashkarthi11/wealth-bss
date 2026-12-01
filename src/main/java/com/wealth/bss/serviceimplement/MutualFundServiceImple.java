package com.wealth.bss.serviceimplement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.wealth.bss.common.model.dao.IfWealthAccountDao;
import com.wealth.bss.common.model.dao.IfWealthInvestmentDao;
import com.wealth.bss.common.model.dto.PaginationDto;
import com.wealth.bss.common.model.entity.WealthAccountEntity;
import com.wealth.bss.common.model.entity.WealthHoldingEntity;
import com.wealth.bss.common.model.entity.WealthInstrumentEntity;
import com.wealth.bss.config.AmfiClient;
import com.wealth.bss.config.CasReader;
import com.wealth.bss.config.CasReader.Fund;
import com.wealth.bss.constants.WealthServiceConstants;
import com.wealth.bss.nexus.service.IfNexusReadService;
import com.wealth.bss.serviceinterface.IfMutualFundService;
import com.wealth.common.generic.BaseError;
import com.wealth.common.generic.KarthiException;
import com.wealth.common.logger.KarthiLogger;

@Service
public class MutualFundServiceImple implements IfMutualFundService {

	private static final KarthiLogger LOGGER = new KarthiLogger(MutualFundServiceImple.class);
	private static final ZoneId ZONE = ZoneId.of(WealthServiceConstants.BROKER_ZONE);

	private final IfWealthAccountDao accountDao;
	private final IfWealthInvestmentDao investmentDao;
	private final AmfiClient amfi;
	private final IfNexusReadService nexusReadService;

	public MutualFundServiceImple(IfWealthAccountDao accountDao, IfWealthInvestmentDao investmentDao, AmfiClient amfi, IfNexusReadService nexusReadService) {
		this.accountDao = accountDao;
		this.investmentDao = investmentDao;
		this.amfi = amfi;
		this.nexusReadService = nexusReadService;
	}

	@Override
	public boolean isStatement(String text) {
		return CasReader.isCas(text);
	}

	@Override
	public List<String> importStatement(String userId, String text) {
		String methodName = "importStatement";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		List<Fund> funds = CasReader.funds(text);
		if (funds.isEmpty()) {
			LOGGER.info(WealthServiceConstants.EXITING + methodName + " | funds=0");
			return List.of();
		}
		Timestamp now = new Timestamp(System.currentTimeMillis());
		List<WealthHoldingEntity> holdings = new ArrayList<>();
		List<String> lines = new ArrayList<>();
		for (Fund fund : funds) {
			holdings.add(holding(fund, now));
			lines.add(fund.name() + ": " + fund.units().stripTrailingZeros().toPlainString() + " units" + (fund.value() == null ? "" : ", ₹" + fund.value().setScale(2, RoundingMode.HALF_UP).toPlainString()));
		}
		int[] result = investmentDao.saveBrokerHoldings(WealthServiceConstants.ACTOR_OWNER, account(userId), WealthServiceConstants.PRICE_SOURCE_CAS, holdings);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, userId);
		nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
		refreshNavs();
		lines.add(0, "Mutual fund statement: " + result[0] + (result[0] == 1 ? " fund saved" : " funds saved") + (result[1] > 0 ? ", " + result[1] + " no longer held" : "") + ". See Investments.");
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | funds=" + result[0] + " closed=" + result[1]);
		return lines;
	}

	@Override
	public int refreshNavs() {
		String methodName = "refreshNavs";
		LOGGER.info(WealthServiceConstants.ENTERING + methodName);
		int stored = 0;
		try {
			List<WealthInstrumentEntity> held = investmentDao.findHeldFunds();
			if (held.isEmpty()) {
				return 0;
			}
			Map<String, AmfiClient.Nav> navs = amfi.navs();
			for (WealthInstrumentEntity fund : held) {
				AmfiClient.Nav nav = navs.get(fund.getIsin());
				if (nav == null) {
					continue;
				}
				// the NAV of a day is stamped at the end of that day (India time), so the same day is stored once
				Timestamp asOf = Timestamp.from(LocalDate.parse(nav.day()).atTime(23, 0).atZone(ZONE).toInstant());
				investmentDao.saveInstrumentPrices(WealthServiceConstants.ACTOR_CRON, fund.getId(), WealthServiceConstants.PRICE_SOURCE_AMFI, List.of(asOf), List.of(nav.value()));
				stored++;
			}
			if (stored > 0) {
				for (String userId : investmentDao.findFundHolders()) {
					nexusReadService.evict(WealthServiceConstants.NEXUS_READ_INVESTMENTS, userId);
					nexusReadService.evict(WealthServiceConstants.NEXUS_READ_ACCOUNTS, userId);
				}
			}
		} catch (RuntimeException e) {
			LOGGER.warn("The mutual fund NAVs were not refreshed (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")");
		}
		LOGGER.info(WealthServiceConstants.EXITING + methodName + " | funds=" + stored);
		return stored;
	}

	// The fund is kept by its ISIN; its NAV comes from AMFI by the same ISIN. The cost is the statement's cost value when it gives one, else units at the statement's NAV.
	private static WealthHoldingEntity holding(Fund fund, Timestamp now) {
		WealthInstrumentEntity instrument = new WealthInstrumentEntity();
		instrument.setAssetClass(WealthServiceConstants.INSTRUMENT_CLASS_MUTUAL_FUND);
		instrument.setSymbol(fund.isin());
		instrument.setName(fund.name().isEmpty() ? fund.isin() : fund.name());
		instrument.setCurrency(WealthServiceConstants.CURRENCY_INR);
		instrument.setUnit(WealthServiceConstants.INSTRUMENT_UNIT_UNIT);
		instrument.setPriceSource(WealthServiceConstants.PRICE_SOURCE_AMFI);
		instrument.setPriceSourceSymbol(fund.isin());
		instrument.setIsin(fund.isin());
		BigDecimal nav = fund.nav() != null && fund.nav().signum() > 0 ? fund.nav()
				: fund.value() != null && fund.value().signum() > 0 ? fund.value().divide(fund.units(), 4, RoundingMode.HALF_UP) : null;
		BigDecimal cost = fund.cost() != null && fund.cost().signum() > 0 ? fund.cost() : nav == null ? BigDecimal.ZERO : fund.units().multiply(nav);
		WealthHoldingEntity holding = new WealthHoldingEntity();
		holding.setInstrument(instrument);
		holding.setQuantity(fund.units());
		holding.setInvestedValue(cost.setScale(2, RoundingMode.HALF_UP));
		// the statement's own NAV is stored at its date, so a newer AMFI NAV wins and an older statement never hides one
		holding.setAsOf(fund.navDay() == null ? now : Timestamp.from(LocalDate.parse(fund.navDay()).atTime(22, 0).atZone(ZONE).toInstant()));
		holding.setLastPrice(nav);
		return holding;
	}

	// The user's Mutual funds account, created on the first import.
	private String account(String userId) {
		PaginationDto lookup = new PaginationDto();
		lookup.setUserId(userId);
		return accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.FUNDS_ACCOUNT_KEY.equals(a.getAccountKey())).findFirst().map(WealthAccountEntity::getId).orElseGet(() -> {
			WealthAccountEntity entity = new WealthAccountEntity();
			entity.setActor(WealthServiceConstants.ACTOR_OWNER);
			entity.setUserId(userId);
			entity.setAccountKey(WealthServiceConstants.FUNDS_ACCOUNT_KEY);
			entity.setBankName(WealthServiceConstants.FUNDS_BANK_NAME);
			entity.setAccountName(WealthServiceConstants.FUNDS_ACCOUNT_NAME);
			entity.setSubtypeCode(WealthServiceConstants.SUBTYPE_MUTUAL_FUND);
			entity.setCurrency(WealthServiceConstants.CURRENCY_INR);
			WealthAccountEntity created = accountDao.insert(entity);
			return created == null ? accountDao.findByUser(lookup).stream().filter(a -> WealthServiceConstants.FUNDS_ACCOUNT_KEY.equals(a.getAccountKey())).findFirst()
					.orElseThrow(() -> new KarthiException(BaseError.WEALTH_ACCOUNT_NOT_FOUND)).getId() : created.getId();
		});
	}
}
