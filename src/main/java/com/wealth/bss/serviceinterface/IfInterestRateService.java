package com.wealth.bss.serviceinterface;

// The savings rate each bank publishes, kept in wealth_bank_rates, and the accounts that follow it.
public interface IfInterestRateService {

	// The nightly call, with no signed-in user, before the interest is worked out. First the banks whose own page states the rate are read: a changed rate ends the stored period the day
	// before and starts a new one from today, with the page and the words read as evidence; a page that cannot be read changes nothing. Then every savings account follows its bank: one
	// with no interest set-up gets one at its bank's rate (whatever the source of that rate), and one already set up moves to a rate read from its bank's page when that differs.
	// A rate entered once never replaces what an account already has. Returns a short note for the job.
	String refresh();
}
