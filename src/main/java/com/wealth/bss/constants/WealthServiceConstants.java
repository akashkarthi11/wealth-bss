package com.wealth.bss.constants;

import java.util.List;

public final class WealthServiceConstants {

	private WealthServiceConstants() {
	}

	public static final String ENTERING = "Entering ";
	public static final String EXITING = "Exiting ";
	public static final String LOG_REJECTED = " | rejected";
	public static final String LOG_SIGNED_IN = " | signed in";

	public static final String REQUEST_CONTEXT_KEY_PREFIX = "requestContext:";

	// Rate-limit keys in Redis.
	public static final String LOGIN_IP_KEY_PREFIX = "login:ip:";
	public static final String LOGIN_EMAIL_KEY_PREFIX = "login:email:";
	public static final String AUTH_IP_KEY_PREFIX = "auth:ip:";

	// Paths of the BSS; the BFF calls the same strings through its Feign client.
	public static final String USERS_BASE = "/wealth-service/api/v1/customers/users";
	public static final String LOGIN = "/login";
	public static final String REGISTER = "/register";
	public static final String ME = "/me";
	public static final String LOGOUT = "/logout";
	public static final String PASSWORD_RESET = "/password/reset";

	// Values of wealth.actor (audit log and the external-balance guard, migrations 0008 and 0012).
	public static final String ACTOR_OWNER = "owner";
	public static final String ACTOR_AGENT = "agent";
	public static final String ACTOR_CRON = "cron";

	public static final int BALANCE_HISTORY_DEFAULT = 30;

	// Admin module paths.
	public static final String ADMIN_BASE = "/wealth-service/api/v1/admin";
	public static final String ROLES_LIST = "/roles/list";
	public static final String ROLES_UPDATE_MENUS = "/roles/update-menus";
	public static final String RECORDS_LIST = "/records/list";

	public static final String ENVIRONMENT_BASE = "/wealth-service/api/v1/admin/environment";
	public static final String ENV_REDIS_GET = "/redis/get";
	public static final String ENV_REDIS_UPDATE = "/redis/update";
	public static final String ENV_REDIS_RESET = "/redis/reset";
	public static final String ENV_REDIS_ACTIVE = "/redis/active";
	public static final String ENV_KAFKA_GET = "/kafka/get";
	public static final String ENV_KAFKA_UPDATE = "/kafka/update";
	public static final String ENV_KAFKA_RESET = "/kafka/reset";
	public static final String ENV_KAFKA_ACTIVE = "/kafka/active";
	public static final String ENV_KAFKA_REFRESH = "/kafka/refresh-time";
	public static final String ENV_KAFKA_CLUSTERS_GET = "/kafka/clusters/get";
	public static final String ENV_KAFKA_CLUSTER_SAVE = "/kafka/clusters/save";
	public static final String ENV_KAFKA_CLUSTER_DELETE = "/kafka/clusters/delete";
	public static final String ENV_KAFKA_PURPOSE_SET = "/kafka/purposes/set";
	public static final String ENV_POSTGRES_GET = "/postgres/get";
	public static final String ENV_POSTGRES_UPDATE = "/postgres/update";
	public static final String ENV_POSTGRES_RESET = "/postgres/reset";
	public static final String ENV_POSTGRES_STANDBY_GET = "/postgres-standby/get";
	public static final String ENV_POSTGRES_ACTIVE = "/postgres/active";
	public static final String ENV_POSTGRES_STANDBY_ACTIVE = "/postgres-standby/active";
	public static final String ENV_ADDRESS_SAVE = "/address/save";
	public static final String ENV_SIGNUP_GET = "/signup/get";
	public static final String ENV_SIGNUP_UPDATE = "/signup/update";
	public static final String ENV_SIGNUP_CLOSE = "/signup/close";
	public static final String ENV_SIGNUP_RESET = "/signup/reset";
	public static final String ENV_JOBS_GET = "/jobs/get";
	public static final String ENV_JOBS_UPDATE = "/jobs/update";
	public static final String ENV_JOBS_RESET = "/jobs/reset";
	// The row of wealth_settings that holds the Angel One fetch job settings (JSON text).
	public static final String SETTING_JOB_BROKER = "job_broker_fetch";
	// The Gmail timed read: its settings row, the admin routes, the user's auto-save route, the internal tick and its lock.
	public static final String SETTING_JOB_GMAIL = "job_gmail_fetch";
	// The daily stock evidence job: its settings row, the admin routes, the internal tick, the once-a-day lock and the waiting between the steps.
	public static final String SETTING_JOB_EVIDENCE = "job_evidence";
	public static final String ENV_EVIDENCE_JOBS_GET = "/jobs/evidence/get";
	public static final String ENV_EVIDENCE_JOBS_UPDATE = "/jobs/evidence/update";
	public static final String ENV_EVIDENCE_JOBS_RESET = "/jobs/evidence/reset";
	public static final String INTERNAL_EVIDENCE_BASE = "/wealth-service/api/v1/internal/evidence";
	public static final String INTERNAL_EVIDENCE_RUN_DUE = "/run-due";
	public static final String INTERNAL_DATABASE_BASE = "/wealth-service/api/v1/internal/database";
	public static final String INTERNAL_DATABASE_COPY = "/copy";
	public static final String INTERNAL_DATABASE_PULL_AGENT = "/pull-agent";
	// The standby database copy job cron: its setting row, the Environment screen routes and the service-to-service read.
	public static final String SETTING_JOB_DATABASE_COPY = "job_database_copy";
	public static final String ENV_DATABASE_COPY_JOBS_GET = "/jobs/database-copy/get";
	public static final String ENV_DATABASE_COPY_JOBS_UPDATE = "/jobs/database-copy/update";
	public static final String ENV_DATABASE_COPY_JOBS_RESET = "/jobs/database-copy/reset";
	public static final String INTERNAL_DATABASE_COPY_CRON = "/copy-cron";
	public static final int DATABASE_COPY_JOB_CRON_MAX_LENGTH = 100;
	public static final String EVIDENCE_JOB_LOCK_PREFIX = "wealth:evidence-job:";
	public static final int EVIDENCE_JOB_LOCK_HOURS = 20;
	// A stock someone just added gets its price history, evidence and Stock Advisor run at once; this lock keeps the next ticks from starting that chain again while it runs or has just failed.
	public static final String EVIDENCE_NEW_STOCKS_LOCK = "wealth:evidence-new-stocks";
	public static final int EVIDENCE_NEW_STOCKS_LOCK_MINUTES = 30;
	public static final String WEB_RESEARCH_LOCK = "wealth:stock-web-research";
	// The news research job: its settings row (wealth_settings), admin routes, deployed interval and allowed range in hours.
	public static final String SETTING_JOB_RESEARCH = "job_research";
	public static final String ENV_RESEARCH_JOBS_GET = "/jobs/research/get";
	public static final String ENV_RESEARCH_JOBS_UPDATE = "/jobs/research/update";
	public static final String ENV_RESEARCH_JOBS_RESET = "/jobs/research/reset";
	// The BFF task job cron: its setting key, the Environment screen routes and the service-to-service read.
	public static final int RESEARCH_JOB_DEFAULT_HOURS = 3;
	public static final int RESEARCH_JOB_MIN_HOURS = 1;
	public static final int RESEARCH_JOB_MAX_HOURS = 24;
	// AI Discover's daily debate cap: its settings row (wealth_settings), admin routes, deployed default and allowed range.
	public static final String SETTING_JOB_DISCOVERY = "job_discovery";
	public static final String ENV_DISCOVERY_JOBS_GET = "/jobs/discovery/get";
	public static final String ENV_DISCOVERY_JOBS_UPDATE = "/jobs/discovery/update";
	public static final String ENV_DISCOVERY_JOBS_RESET = "/jobs/discovery/reset";
	public static final int DISCOVERY_JOB_MIN_DEBATES = 1;
	public static final int DISCOVERY_JOB_MAX_DEBATES = 300;
	public static final int DISCOVERY_JOB_DEFAULT_DEBATES = 8;
	public static final int WEB_RESEARCH_MAX_CALLS = 5;
	public static final String USAGE_JOB_EVIDENCE = "stock-evidence";
	// The default start time (IST) and the earliest and latest an admin may choose: after the market's final minutes, so a half-finished day is never stored.
	public static final int EVIDENCE_JOB_DEFAULT_HOUR = 17;
	public static final int EVIDENCE_JOB_DEFAULT_MINUTE = 0;
	public static final int EVIDENCE_JOB_EARLIEST_MINUTE_OF_DAY = 16 * 60;
	public static final int EVIDENCE_JOB_LATEST_MINUTE_OF_DAY = 23 * 60 + 59;
	public static final long EVIDENCE_JOB_POLL_MILLIS = 15_000L;
	public static final long EVIDENCE_JOB_MAX_WAIT_MILLIS = 40L * 60_000L;
	public static final String ENV_GMAIL_JOBS_GET = "/jobs/gmail/get";
	public static final String ENV_GMAIL_JOBS_UPDATE = "/jobs/gmail/update";
	public static final String ENV_GMAIL_JOBS_RESET = "/jobs/gmail/reset";
	public static final String GMAIL_AUTO_SAVE = "/auto-save";
	public static final String INTERNAL_GMAIL_BASE = "/wealth-service/api/v1/internal/gmail";
	public static final String INTERNAL_GMAIL_SYNC_DUE = "/sync-due";
	public static final String GMAIL_TICK_LOCK = "wealth:gmail-fetch:lock";
	public static final int GMAIL_TICK_LOCK_SECONDS = 50;
	public static final String USAGE_JOB_GMAIL_FETCH = "gmail-fetch";
	public static final int GMAIL_INTERVAL_DEFAULT = 15;
	public static final int[] GMAIL_INTERVALS = { 5, 15, 30, 60 };
	public static final int JOB_HOLIDAY_RUNS_MIN = 2;
	public static final int JOB_HOLIDAY_RUNS_MAX = 10;
	public static final int JOB_HOLIDAY_MINUTES_MIN = 10;
	public static final int JOB_HOLIDAY_MINUTES_MAX = 120;
	public static final String INTERNAL_SETTINGS_BASE = "/wealth-service/api/v1/internal/settings";
	public static final String INTERNAL_PICK = "/pick";
	public static final String HEADER_SERVICE_KEY = "X-Service-Key";
	public static final String SETTING_REDIS = "redis";
	public static final String SETTING_KAFKA = "kafka";
	public static final String SETTING_KAFKA_CLUSTERS = "kafka_clusters";
	// One JSON row: the Active / Inactive switches (Redis, Kafka, the two standby databases) and the Kafka data refresh time, so a restart keeps them.
	public static final String SETTING_SWITCHES = "env_switches";
	public static final String SETTING_UI_TO_BFF = "ui_to_bff";
	public static final String SETTING_BFF_TO_BSS = "bff_to_bss";
	// Sign-up access code: saved = the admin's code, closed = no one can sign up, deployed = the WEALTH_ACCESS_KEY of the server.
	public static final String SETTING_SIGNUP_CODE = "signup_code";
	public static final String SIGNUP_SAVED = "saved";
	public static final String SIGNUP_CLOSED = "closed";
	public static final String SIGNUP_DEPLOYED = "deployed";
	public static final int ACCESS_CODE_MIN_LENGTH = 10;
	public static final String STATUS_UP = "UP";
	public static final String STATUS_DOWN = "DOWN";
	public static final String STATUS_NOT_CONFIGURED = "NOT_CONFIGURED";
	public static final String STATUS_OFF = "OFF";
	public static final String LINK_LOCAL_PREFIX = "169.254.";
	public static final int KAFKA_SERVERS_MAX = 5;
	public static final int KAFKA_CLUSTERS_MAX = 5;
	public static final String KAFKA_PURPOSE_MONEY = "money-events";
	public static final String KAFKA_PURPOSE_TRANSACTIONS = "cmd-transactions";
	public static final String KAFKA_PURPOSE_INVESTMENTS = "cmd-investments";
	public static final String KAFKA_PURPOSE_DEAD_LETTERS = "dead-letters";
	public static final int ORIGIN_MAX_LENGTH = 200;
	public static final int USERNAME_MAX_LENGTH = 100;

	public static final String ACCOUNTS_BASE = "/wealth-service/api/v1/accounts";
	public static final String ACCOUNTS_LIST = "/list";
	public static final String ACCOUNTS_DETAIL = "/detail";
	public static final String ACCOUNTS_SUBTYPES = "/subtypes";
	public static final String ACCOUNTS_SPLITS_LIST = "/splits/list";
	public static final String ACCOUNTS_REFRESH = "/refresh";
	public static final String ACCOUNTS_CREATE = "/create";
	public static final String ACCOUNTS_UPDATE = "/update";
	public static final String ACCOUNTS_BALANCE_RECORD = "/balances/record";
	public static final String ACCOUNTS_FD_TERMS_UPDATE = "/fd-terms/update";
	public static final String ACCOUNTS_BILLING_UPDATE = "/billing/update";
	public static final int BILLING_DAY_MAX = 31;
	public static final String ACCOUNTS_CARD_UPDATE = "/card/update";
	public static final String ACCOUNTS_CLOSE = "/close";
	public static final String ACCOUNTS_REOPEN = "/reopen";
	public static final String SUBTYPE_CREDIT_CARD = "credit_card";
	public static final long CARD_AMOUNT_MAX = 10_000_000_000L;
	public static final String VALUATION_BALANCE = "balance";
	public static final String BALANCE_VERIFIED = "verified";
	public static final String BALANCE_REPORTED = "reported";
	public static final String BALANCE_STALE = "stale";
	public static final double BALANCE_ABS_MAX = 1e12;
	public static final int BALANCE_NOTE_MAX_LENGTH = 300;
	public static final String BALANCE_COMBINED_NOTE = "Combined balance %s less the card's available credit %s";
	public static final String BALANCE_ALREADY_STORED = "already_stored";
	public static final List<String> SUBTYPES_WITH_ACCOUNT_COPY = List.of("savings", "current");
	// adding an account: limits, currencies, the fixed-deposit type and its allowed payout and compounding
	public static final int ACCOUNT_TEXT_MAX_LENGTH = 80;
	public static final int ACCOUNT_MASK_MAX_LENGTH = 20;
	public static final String CURRENCY_USD = "USD";
	public static final String SUBTYPE_FIXED_DEPOSIT = "fixed_deposit";
	public static final String SUBTYPE_US_BROKERAGE = "us_brokerage";
	public static final List<String> FD_PAYOUTS = List.of("cumulative", "monthly", "quarterly", "yearly");
	public static final List<String> FD_COMPOUNDING = List.of("simple", "monthly", "quarterly", "half_yearly", "yearly");
	public static final String INVESTMENTS_BASE = "/wealth-service/api/v1/investments";
	public static final String INVESTMENTS_LIST = "/list";
	public static final String INVESTMENTS_REFRESH = "/refresh";
	public static final String INVESTMENTS_PRICE_HISTORY = "/price-history";
	public static final String INVESTMENTS_PRICE_CLOSES = "/price-closes";
	public static final int PRICE_CHART_SYMBOL_MAX = 40;
	public static final String TRANSACTIONS_BASE = "/wealth-service/api/v1/transactions";
	public static final String TRANSACTIONS_LIST = "/list";
	public static final String TRANSACTIONS_SUMMARY = "/summary";
	public static final String TRANSACTIONS_REFRESH = "/refresh";
	public static final String TRANSACTIONS_CREATE = "/create";
	public static final String TRANSACTIONS_DELETE = "/delete";
	public static final String TRANSACTIONS_CATEGORY_SIMILAR = "/category/similar";
	public static final String TRANSACTIONS_CATEGORY_SET = "/category/set";
	public static final String TRANSACTIONS_CATEGORY_RULES = "/category/rules";
	public static final String TRANSACTIONS_CATEGORY_RULE_DELETE = "/category/rule/delete";
	public static final String TRANSACTIONS_CATEGORY_RENAME = "/category/rename";
	public static final String TRANSACTIONS_WORKFLOW_LIST = "/workflow/list";
	public static final String TRANSACTIONS_WORKFLOW_DECIDE = "/workflow/decide";
	public static final String TRANSACTIONS_WORKFLOW_JUDGE = "/workflow/judge";
	// statement lines: where a transaction came from, what it is called when nothing better is known, and how alike two descriptions must be to be the same payment
	public static final String STATEMENT_REF_PREFIX = "stmt:";
	public static final String STATEMENT_CATEGORY = "Bank statement";
	public static final String STATEMENT_KIND_DEBIT = "expense";
	public static final String STATEMENT_KIND_INCOME = "income";
	// A debit and a credit of the same amount on two of the user's accounts within this many minutes are one own payment (kind own_payment).
	public static final int SELF_TRANSFER_WINDOW_MINUTES = 10;
	public static final String DIRECTION_DEBIT = "debit";
	public static final String DIRECTION_CREDIT = "credit";
	public static final String WORKFLOW_POSSIBLE_DUPLICATE = "possible_duplicate";
	public static final String WORKFLOW_PARSE_UNSURE = "parse_unsure";
	public static final String WORKFLOW_SUSPICIOUS = "suspicious";
	public static final String WORKFLOW_SOURCE_ALERT = "alert";
	public static final String WORKFLOW_SOURCE_STATEMENT = "statement";
	public static final String WORKFLOW_SOURCE_BALANCE = "balance";
	public static final String WORKFLOW_BALANCE_GAP = "balance_gap";
	public static final String BALANCE_GAP_REF_PREFIX = "balance:";
	public static final java.math.BigDecimal BALANCE_GAP_MIN = new java.math.BigDecimal("1.00");
	public static final String REVIEW_ACCEPTED = "accepted";
	public static final String WORKFLOW_OPEN = "open";
	public static final String WORKFLOW_MERGED = "merged";
	public static final String WORKFLOW_ACCEPTED = "accepted";
	public static final String WORKFLOW_DISMISSED = "dismissed";
	public static final String DECISION_MERGE = "merge";
	public static final String DECISION_ACCEPT = "accept";
	public static final String DECISION_DISMISS = "dismiss";
	public static final String DECISION_RESTORE = "restore";
	public static final double STATEMENT_SIMILARITY_MIN = 0.2;
	public static final int STATEMENT_TOKEN_MIN_LENGTH = 3;
	public static final int STATEMENT_DESCRIPTION_MAX_LENGTH = 300;
	public static final int STATEMENT_REF_MAX_LENGTH = 200;
	public static final int STATEMENT_DIGITS_MAX_LENGTH = 40;
	public static final String NEXUS_READ_TRANSACTIONS = "transactions";
	public static final String TRANSACTION_UNASSIGNED = "Unassigned";
	public static final int TRANSACTIONS_PAGE_DEFAULT = 50;
	public static final int TRANSACTIONS_PAGE_MAX = 200;
	public static final int TRANSACTION_SEARCH_MAX_LENGTH = 100;
	public static final int TRANSACTION_CATEGORY_MAX_LENGTH = 60;
	public static final int TRANSACTION_DESCRIPTION_MAX_LENGTH = 180;
	public static final int TRANSACTION_REFERENCE_MAX_LENGTH = 120;
	public static final double TRANSACTION_AMOUNT_MAX = 1e12;
	public static final String DAY_PATTERN = "^[0-9]{4}-[0-9]{2}-[0-9]{2}$";
	public static final List<String> TRANSACTION_KINDS = List.of("income", "expense", "transfer", "own_payment", "investment", "liability");
	public static final String INVESTMENTS_HOLDING_SAVE = "/holdings/save";
	public static final String INVESTMENTS_HOLDING_CLOSE = "/holdings/close";
	public static final String INVESTMENTS_BOND_LIST = "/bond/list";
	public static final String INVESTMENTS_BOND_LOOKUP = "/bond/lookup";
	public static final String INVESTMENTS_BOND_SAVE = "/bond/save";
	public static final String PRICE_SOURCE_MANUAL = "manual";
	public static final String BROKER_CASH_NOTE = "Angel One funds: available cash (may include margin)";
	public static final String UUID_PATTERN = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";
	public static final int HOLDING_NAME_MAX_LENGTH = 80;
	public static final int HOLDING_SYMBOL_MAX_LENGTH = 40;
	public static final double HOLDING_QUANTITY_MAX = 1e12;
	public static final List<String> HOLDING_UNITS = List.of("share", "unit", "g");
	// the asset classes an account type may hold
	public static final java.util.Map<String, List<String>> HOLDING_ASSET_CLASSES = java.util.Map.of("demat_equity", List.of("indian_equity"), "mutual_fund", List.of("indian_mutual_fund"),
			"us_brokerage", List.of("us_equity", "us_etf"), "digital_gold", List.of("precious_metal"), "digital_silver", List.of("precious_metal"), "bond", List.of("bond"));
	public static final String PEOPLE_BASE = "/wealth-service/api/v1/people";
	public static final String PEOPLE_LIST = "/list";
	public static final String PEOPLE_REFRESH = "/refresh";
	public static final String PEOPLE_SPLIT_CREATE = "/splits/create";
	public static final String PEOPLE_SPLIT_CANCEL = "/splits/cancel";
	public static final String PEOPLE_ENTRY_CREATE = "/entries/create";
	public static final String PEOPLE_SHARE_PAID = "/shares/paid";
	public static final String PEOPLE_ROUNDOFF = "/roundoff";
	public static final String PEOPLE_RECORDS_UPDATE = "/records/update";
	public static final String PEOPLE_SAVE = "/persons/save";
	public static final String PEOPLE_KIND_PERSONAL = "personal";
	public static final String PEOPLE_KIND_PLATFORM = "p2p_platform";
	public static final String PEOPLE_STATUS_SETTLED = "settled";
	public static final double PEOPLE_RATE_MAX = 100;
	public static final String PEOPLE_FIELD_NAME = "name";
	public static final String PEOPLE_FIELD_KIND = "kind";
	public static final String PEOPLE_FIELD_DUE_ON = "dueOn";
	public static final String PEOPLE_FIELD_RATE = "annualRate";
	public static final String PEOPLE_FIELD_STATUS = "status";
	public static final String PEOPLE_FIELD_NOTE = "note";
	public static final String PEOPLE_FIELD_HIDDEN = "hidden";
	public static final String PEOPLE_FIELD_MOBILE = "mobile";
	public static final String PEOPLE_FIELD_EMAIL = "email";
	public static final int PEOPLE_EMAIL_MAX_LENGTH = 254;
	public static final String PEOPLE_REMINDER_EMAIL = "/reminders/email";
	public static final int PEOPLE_REMINDER_MAX = 50;
	public static final String PEOPLE_REMINDER_SMS = "/reminders/sms";
	public static final String PEOPLE_REMINDER_SMS_CANCEL = "/reminders/sms/cancel";
	public static final String PEOPLE_REMINDER_SMS_TEST = "/reminders/sms/test";
	public static final String SMS_OUTBOX = "/wealth-service/api/v1/sms-ingest/outbox";
	public static final String SMS_SENT = "/wealth-service/api/v1/sms-ingest/sent";
	public static final int SMS_OUTBOX_PER_DAY = 20;
	public static final int SMS_OUTBOX_BATCH = 5;
	public static final int SMS_OUTBOX_BODY_MAX = 300;
	public static final int SMS_SCHEDULE_MAX_DAYS = 60;
	public static final int SMS_SCHEDULE_FROM_HOUR = 9;
	public static final int SMS_OUTBOX_ERROR_MAX = 200;
	public static final int SMS_PHONE_FRESH_MINUTES = 30;
	public static final int SMS_OUTBOX_STALE_MINUTES = 15;
	public static final int SMS_SENT_MAX = 10;
	public static final String PEOPLE_SHARE_UPDATE = "/share/update";
	public static final String PEOPLE_MERGE = "/persons/merge";
	public static final String PEOPLE_REPAYMENT_DECIDE = "/repayments/decide";
	public static final String PEOPLE_ALIAS_OPTIONS = "/aliases/options";
	public static final String PEOPLE_ALIAS_LINK = "/aliases/link";
	public static final int PEOPLE_REPAYMENT_DAYS = 90;
	public static final int PEOPLE_ALIAS_MAX = 3;
	public static final int PEOPLE_REPAYMENT_MAX = 20;
	public static final String PEOPLE_KIND_INCOME = "income";
	public static final int PEOPLE_ALIAS_MAX_LENGTH = 60;
	public static final String PEOPLE_REPAYMENT_NOTE = "Repayment received";
	public static final String PEOPLE_COMMENT_CREATE = "/comments/create";
	public static final String PEOPLE_ENTRY_NOTE = "/entries/note";
	public static final String PEOPLE_REQUEST_DECIDE = "/requests/decide";
	public static final String LEND_VIEW_PAID = "/paid";
	public static final String LEND_VIEW_REMARK = "/remark";
	public static final String ACTOR_LEND_LINK = "lend-link";
	public static final String LEND_PAID_RATE_KEY = "lendpaid:";
	public static final long LEND_PAID_IP_LIMIT = 10;
	public static final String LEND_REMARK_RATE_KEY = "lendremark:";
	public static final long LEND_REMARK_IP_LIMIT = 30;
	public static final int LEND_PAID_PENDING_MAX = 3;
	public static final double LEND_PAID_AMOUNT_MAX = 1e9;
	public static final String LEND_PAID_MIN_DAY = "2000-01-01";
	public static final int LEND_PAID_NOTE_MAX = 200;
	public static final int LEND_REMARKS_PER_DAY = 20;
	public static final int ENTRY_NOTE_MAX_LENGTH = 200;
	public static final String PEOPLE_AUTHOR_OWNER = "owner";
	public static final String PEOPLE_AUTHOR_PERSON = "person";
	public static final String PEOPLE_DECISION_ACCEPT = "accept";
	public static final String PEOPLE_DECISION_DECLINE = "decline";
	public static final String PEOPLE_REQUEST_PENDING = "pending";
	public static final double PEOPLE_COVERS_TOLERANCE = 0.004;
	public static final String LEND_VIEW_BASE = "/wealth-service/api/v1/lend-view";
	public static final String LEND_VIEW_VIEW = "/view";
	public static final String SHARE_PATH_PREFIX = "/l/";
	public static final String SHARE_TOKEN_PATTERN = "^[A-Za-z0-9_-]{32,64}$";
	public static final int SHARE_TOKEN_BYTES = 24;
	public static final String LEND_VIEW_RATE_KEY = "lendview:";
	public static final long LEND_VIEW_IP_LIMIT = 120;
	public static final long LEND_VIEW_WINDOW_SECONDS = 3600;
	// ---- bank SMS from a linked phone (migration 0079): the phone's own secret token is in the body of the public push ----
	public static final String SMS_BASE = "/wealth-service/api/v1/sms";
	public static final String SMS_DEVICE_CREATE = SMS_BASE + "/device/create";
	public static final String SMS_DEVICE_LIST = SMS_BASE + "/device/list";
	public static final String SMS_DEVICE_REVOKE = SMS_BASE + "/device/revoke";
	public static final String SMS_PUSH = "/wealth-service/api/v1/sms-ingest/push";
	public static final String SMS_BANKS = "/wealth-service/api/v1/sms-ingest/banks";
	public static final String SMS_SUGGEST = "/wealth-service/api/v1/sms-ingest/suggest";
	public static final String SMS_SENDERS_LIST = SMS_BASE + "/senders/list";
	public static final String SMS_SENDERS_DECIDE = SMS_BASE + "/senders/decide";
	public static final String SMS_SENDERS_ADD = SMS_BASE + "/senders/add";
	public static final String SMS_SENDERS_UPDATE = SMS_BASE + "/senders/update";
	public static final String SMS_SENDERS_DELETE = SMS_BASE + "/senders/delete";

	// Plain chat through Spring AI (Ollama).
	public static final String AI_CHAT_ASK = "/wealth-service/api/v1/ai-chat/ask";
	public static final String AI_CHAT_STREAM = "/wealth-service/api/v1/ai-chat/stream";
	public static final int AI_CHAT_PROMPT_MAX = 4000;
	public static final int AI_CHAT_HISTORY_MAX = 10;
	public static final String AI_CHAT_ROLE_USER = "user";
	public static final String AI_CHAT_ROLE_ASSISTANT = "assistant";
	// The assistant's instructions; the user's figures, latest transactions and holdings follow.
	public static final String AI_CHAT_SYSTEM = "You are the assistant inside a personal money app. Answer in short, plain English. Amounts are in Indian rupees (INR). "
			+ "Use only the figures given below. If a question needs details you do not have (older transactions, other accounts), say so and point to the Banks, Transactions or Investments screen. "
			+ "You may report what the AI Stock Advisor, AI Discover, AI Discover 2 and Order Blocks sections below say about a stock, naming which one says it, as ideas to research and not as advice; for anything else give no investment, tax or legal advice and say that a licensed adviser should decide. Never ask for passwords, PINs or full account numbers.";
	public static final String AI_CHAT_FIGURES = " Figures for this user: bank accounts %d; cards and loans %d; investment accounts %d; cash in banks INR %s; investments INR %s; liabilities INR %s; net worth INR %s.";
	public static final int AI_CHAT_TRANSACTIONS_MAX = 50;
	public static final int AI_CHAT_HOLDINGS_MAX = 20;
	public static final int AI_CHAT_CLOSES_MAX = 30;
	public static final String AI_CHAT_TRANSACTIONS = " Your latest transactions (date, kind, category, amount INR, description, account):";
	public static final String AI_CHAT_TRANSACTION_LINE = "\n- %s %s %s %s %s (%s)";
	public static final String AI_CHAT_HOLDINGS = " Your holdings (symbol, name, quantity, average price, latest price, value INR, gain INR) with recent daily closes oldest first:";
	public static final String AI_CHAT_HOLDING_LINE = "\n- %s %s qty %s avg %s price %s value %s gain %s closes %s";
	public static final int AI_CHAT_BOARD_MAX = 30;
	public static final int AI_CHAT_TOP_MAX = 10;
	public static final String AI_CHAT_ADVISOR = " AI Stock Advisor on stocks held by anyone (symbol, decision, confidence, summary, biggest risk):";
	public static final String AI_CHAT_ADVISOR_LINE = "\n- %s %s decision %s confidence %s: %s Risk: %s";
	public static final String AI_CHAT_DISCOVER = " AI Discover ideas (symbol, company, confidence, buy price, quantity, reason, risk):";
	public static final String AI_CHAT_DISCOVER_LINE = "\n- %s %s confidence %s buy %s qty %s: %s Risk: %s";
	public static final String AI_CHAT_DISCOVER2 = " AI Discover 2 ranked list (rank, symbol, sector, price, fair value, entry price, score, held, thesis, risks, bear/base/bull):";
	public static final String AI_CHAT_DISCOVER2_LINE = "\n- %d %s %s price %s fair %s entry %s score %s held %s: %s Risks: %s Bear: %s Base: %s Bull: %s";
	public static final String AI_CHAT_ORDER_BLOCKS = " Order Blocks board, best score first (symbol, price, change %%, day and 15m bias, label, score, zone, support, resistance, ATR %%, AI verdict, rationale):";
	public static final String AI_CHAT_ORDER_BLOCK_LINE = "\n- %s price %s chg %s%% bias %s/%s %s score %d zone %s %s %s-%s support %s-%s resistance %s-%s atr %s verdict %s: %s";
	public static final int AI_CHAT_ADMIN_USERS_MAX = 100;
	// For an admin only: one line per user (email, counts, totals), sent to the AI provider on the admin's own question.
	public static final String AI_CHAT_ADMIN = " The caller is an admin and may ask about all users. All users' figures:";
	public static final String AI_CHAT_USER_LINE = "\n- %s: bank accounts %d; cards and loans %d; investment accounts %d; cash INR %s; investments INR %s; liabilities INR %s; net worth INR %s.";
	public static final String AI_CHAT_NO_FIGURES = " The user's figures are not available right now; say so if asked about them.";

	// Settings > Claude work (admin, read only): the work items of the claude_agent handler in wealth_job_queue.
	public static final String CLAUDE_WORK_BASE = "/wealth-service/api/v1/claude-work";
	public static final String CLAUDE_WORK_LIST = CLAUDE_WORK_BASE + "/list";
	public static final String CLAUDE_WORK_STOP = CLAUDE_WORK_BASE + "/stop";
	public static final String CLAUDE_AGENT_HANDLER = "claude_agent";
	public static final int CLAUDE_WORK_LIMIT = 100;
	public static final int CLAUDE_WORK_TEXT_MAX = 2000;
	public static final String CLAUDE_WORK_ADD = CLAUDE_WORK_BASE + "/add";
	public static final int CLAUDE_WORK_INSTRUCTION_MAX = 1000;
	// Most items waiting or running at once; a new one is refused above this.
	public static final int CLAUDE_WORK_OPEN_MAX = 20;
	// Far above any time budget the app's own worker has, so that worker (claimNext) never takes a Claude item.
	public static final int CLAUDE_WORK_BUDGET_MS = 2000000000;
	public static final int CLAUDE_WORK_PRIORITY = 90;
	public static final String SMS_SENDER_PATTERN = "^[A-Z0-9-]{2,20}$";
	public static final String SMS_SENDER_APPROVED = "approved";
	public static final String SMS_SENDER_PENDING = "pending";
	public static final String SMS_SENDER_REJECTED = "rejected";
	public static final int SMS_BANK_WORD_MAX = 60;
	public static final String ACTOR_SMS_DEVICE = "sms-device";
	public static final String SMS_REF_PREFIX = "sms:";
	public static final String SMS_CATEGORY = "Bank SMS";
	public static final String SMS_BALANCE_NOTE = "Balance stated in a bank SMS";
	public static final String SMS_BALANCE_ENTERED_BY = "sms";
	public static final long SMS_BALANCE_MAX_AGE_HOURS = 24;
	public static final String SMS_BILL_KEY_PREFIX = "sms-";
	public static final String SMS_BILL_FREQUENCY = "monthly";
	public static final List<String> IMPORT_CATEGORIES = List.of("Bank SMS", "Bank alert", "Bank statement");
	public static final int SMS_DEVICES_MAX = 5;
	public static final int SMS_LABEL_MAX = 40;
	public static final int SMS_PUSH_MAX = 50;
	public static final int SMS_BODY_MAX = 1000;
	public static final int SMS_SENDER_MAX = 40;
	public static final int SMS_ID_MAX = 60;
	public static final int SMS_TOKEN_BYTES = 32;
	public static final String SMS_TOKEN_PATTERN = "^[A-Za-z0-9_-]{32,64}$";
	public static final String SMS_PUSH_RATE_KEY = "smspush:";
	public static final long SMS_PUSH_IP_LIMIT = 300;
	public static final String SMS_BAD_TOKEN_RATE_KEY = "smsbad:";
	public static final long SMS_BAD_TOKEN_IP_LIMIT = 20;
	public static final int PEOPLE_ENTRY_MAX_TRANSACTIONS = 500;
	public static final double PEOPLE_AMOUNT_MAX = 1e12;
	public static final String PEOPLE_TRANSFER_LINKED = "linked";
	public static final String PEOPLE_KIND_TRANSFER = "transfer";
	public static final String PEOPLE_ALREADY_PAID = "paid";
	public static final String PEOPLE_SPLIT_EQUAL = "equal";
	public static final String PEOPLE_SPLIT_AMOUNTS = "amounts";
	public static final int PEOPLE_SPLIT_MAX_PEOPLE = 50;
	public static final int PEOPLE_NAME_MAX_LENGTH = 80;
	public static final int PEOPLE_TITLE_MAX_LENGTH = 120;
	public static final int PEOPLE_NOTE_MAX_LENGTH = 300;
	public static final double PEOPLE_SPLIT_TOTAL_MAX = 1e12;
	// People (money lent and split bills): states, labels and limits of the list
	public static final String PEOPLE_STATUS_OPEN = "open";
	public static final String PEOPLE_STATUS_REMOVED = "removed";
	public static final String PEOPLE_STATUS_WRITTEN_OFF = "written_off";
	public static final String PEOPLE_STATUS_ACTIVE = "active";
	public static final String PEOPLE_DIRECTION_OUT = "out";
	public static final String PEOPLE_DIRECTION_IN = "in";
	public static final String PEOPLE_ITEM_TRANSFER = "transfer";
	public static final String PEOPLE_ITEM_CARRIED = "carried";
	public static final String PEOPLE_ITEM_MANUAL = "manual";
	public static final String PEOPLE_ITEM_BILL = "bill";
	public static final String PEOPLE_LABEL_CARRIED = "Carried from round-off";
	public static final String PEOPLE_LABEL_PAID_SHARE = "Paid share of ";
	public static final String PEOPLE_LABEL_A_BILL = "a bill";
	public static final String PEOPLE_LABEL_LENT = "Lent";
	public static final String PEOPLE_LABEL_PAID_BACK = "Paid back";
	public static final String PEOPLE_LABEL_SHARE_OF = "Share of ";
	public static final String PEOPLE_NAME_YOU = "You";
	public static final String PEOPLE_SOURCE_SEPARATOR = " \u00b7 ";
	public static final String PEOPLE_RUPEE = "\u20b9";
	public static final int PEOPLE_UNLINKED_PER_PERSON_MAX = 40;
	public static final int PEOPLE_SUGGESTION_MAX = 30;
	public static final double PEOPLE_OVERPAID_LIMIT = 0.004;
	public static final double PEOPLE_DAYS_PER_YEAR = 365.0;
	public static final int MONEY_SCALE = 2;
	public static final int PRICE_SCALE = 4;

	public static final String ACCOUNT_ACTIVE = "active";
	public static final String ACCOUNT_CLOSED = "closed";
	public static final String CURRENCY_INR = "INR";
	public static final String CATEGORY_CASA = "CASA";
	public static final String CATEGORY_INVESTMENT = "INVESTMENT";
	public static final String CATEGORY_LIABILITY = "LIABILITY";
	public static final String BALANCE_PENDING_RECONCILIATION = "pending_reconciliation";
	public static final String BALANCE_ESTIMATED = "estimated";
	public static final String VALUATION_HOLDINGS = "holdings";
	public static final int BALANCE_HISTORY_ROWS = 30;


	public static final String ROLES_CREATE = "/roles/create";
	public static final String USERS_LIST = "/users/list";
	public static final String USERS_SET_ROLE = "/users/set-role";
	public static final String USERS_SET_ACTIVE = "/users/set-active";
	public static final String USERS_REMOVE = "/users/remove";
	public static final int ROLE_LABEL_MAX_LENGTH = 40;
	public static final int ROLE_KEY_MAX_LENGTH = 30;
	public static final String STARTING_MENU = "overview";

	public static final String THIRD_PARTY_BASE = "/wealth-service/api/v1/admin/connections";
	public static final String THIRD_PARTY_LIST = "/list";
	public static final String THIRD_PARTY_SAVE = "/save";
	public static final String THIRD_PARTY_TEST = "/test";
	public static final String THIRD_PARTY_REMOVE = "/remove";
	public static final String THIRD_PARTY_FETCH = "/fetch";
	public static final String THIRD_PARTY_OVERVIEW = "/overview";
	public static final String BROKER_ANGEL_ONE = "angel-one";
	public static final String GMAIL_BASE = "/wealth-service/api/v1/gmail";
	public static final String GMAIL_STATUS = "/status";
	public static final String GMAIL_CONNECT_URL = "/connect-url";
	public static final String GMAIL_CONNECT_FINISH = "/connect-finish";
	public static final String GMAIL_TEST = "/test";
	public static final String GMAIL_DISCONNECT = "/disconnect";
	public static final String GMAIL_APP_SAVE = "/app-save";
	public static final String GMAIL_APP_REMOVE = "/app-remove";
	public static final String GMAIL_STATEMENT_SAVE = "/statement-save";
	public static final String GMAIL_STATEMENT_CLEAR = "/statement-clear";
	public static final String GMAIL_STATEMENT_REVEAL = "/statement-reveal";
	public static final String GMAIL_STATEMENTS = "/statements";
	public static final String GMAIL_STATEMENT_LIST = "/statement-list";
	public static final String GMAIL_STATEMENT_ACCEPT = "/statement-accept";
	public static final String GMAIL_STATEMENT_HISTORY = "/statement-history";
	public static final String GMAIL_STATEMENT_UPLOAD = "/statement-upload";
	public static final String GMAIL_STATEMENT_RETRY = "/statement-retry";
	public static final String GMAIL_STATEMENT_DOWNLOAD = "/statement-download";
	public static final String GMAIL_STATEMENT_AI = "/statement-ai";
	public static final String GMAIL_STATEMENT_ROWS = "/statement-rows";
	public static final String BROKER_BASE = "/wealth-service/api/v1/broker";
	public static final String BROKER_STATUS = "/status";
	public static final String BROKER_SAVE = "/save";
	public static final String BROKER_TEST = "/test";
	public static final String BROKER_FETCH = "/fetch";
	public static final String BROKER_FETCH_ALL = "/fetch-all";
	// wealth-ui stops waiting after 20 s, so the brokers together get less; a slower one goes on in the background.
	public static final long BROKER_FETCH_ALL_WAIT_MILLIS = 15_000L;
	public static final String BROKER_DONE = "done";
	public static final String BROKER_FAILED = "failed";
	public static final String BROKER_SIGN_IN = "sign_in_needed";
	public static final String BROKER_NOT_CONNECTED = "not_connected";
	public static final String BROKER_RUNNING = "running";
	public static final String BROKER_CASH_NOT_READ = "; cash not read";
	public static final String BROKER_REMOVE = "/remove";
	public static final String BROKER_VALUES = "/values";
	public static final int BROKER_VALUE_MAX = 200;
	public static final String INDSTOCKS = "indstocks";
	public static final String INDSTOCKS_BASE = "/wealth-service/api/v1/indstocks";
	public static final String INDSTOCKS_PROBE_PATH = "/portfolio/holdings";
	public static final String INDSTOCKS_ORDER_BOOK_PATH = "/order-book";
	public static final int INDSTOCKS_TOKEN_MAX = 500;
	public static final String INDSTOCKS_TOKEN_PATH = "/generate/token";
	public static final String INDSTOCKS_TOKEN_HOST = "https://api.indmoney.com";
	public static final String INDSTOCKS_API_HOST = "https://api.indstocks.com";
	public static final long INDSTOCKS_AUTO_RETRY_MILLIS = 30 * 60_000L;
	public static final int INDSTOCKS_TOKEN_END_HOUR = 7;
	public static final String INDSTOCKS_ACCOUNT_KEY = "indstocks-demat";
	public static final String INDSTOCKS_BANK_NAME = "INDstocks";
	public static final String INDSTOCKS_US_ACCOUNT_KEY = "indstocks-us";
	public static final String INDSTOCKS_US_ACCOUNT_NAME = "US stocks";
	public static final String INDSTOCKS_US_PORTFOLIO_PATH = "/global/v1/portfolio?is_active=true&limit=10&offset=";
	public static final int INDSTOCKS_US_MAX_PAGES = 20;

	// Rewards: the signed-in user's credited and expected cashback, read in India time.
	public static final String REWARDS_BASE = "/wealth-service/api/v1/rewards";
	public static final String REWARDS_VIEW = "/view";
	public static final String REWARD_ZONE = "Asia/Kolkata";
	// how long after a payment its cashback can arrive
	public static final int REWARD_LINK_DAYS = 60;
	public static final String REWARDS_OFFERS = "/offers";
	public static final String REWARDS_OFFER_SAVE = "/offers/save";
	public static final String REWARDS_OFFER_DELETE = "/offers/delete";
	public static final String GROWW = "groww";
	public static final String GROWW_BASE = "/wealth-service/api/v1/groww";
	public static final String GROWW_TOKEN_PATH = "/v1/token/api/access";
	public static final String GROWW_HOLDINGS_PATH = "/v1/holdings/user";
	public static final String GROWW_ACCOUNT_KEY = "groww-demat";
	public static final String GROWW_BANK_NAME = "Groww";
	public static final int GROWW_TOKEN_MAX = 2000;
	public static final int GROWW_TOKEN_END_HOUR = 6;
	public static final long GROWW_AUTO_RETRY_MILLIS = 30 * 60_000L;

	// Tax: the signed-in user's income tax estimate for one tax year (the year it starts in), from their transactions, what they typed in, and the rules of the year.
	public static final String TAX_BASE = "/wealth-service/api/v1/tax";
	public static final String TAX_SUMMARY = "/summary";
	public static final String TAX_INPUTS_SAVE = "/inputs/save";
	public static final String TAX_HOLDING_DATE_SAVE = "/holding-date/save";
	public static final String TAX_CLASS_US_EQUITY = "us_equity";
	public static final int TAX_FOREIGN_LONG_MONTHS = 24;
	public static final java.time.LocalDate TAX_EARLIEST_BUY_DAY = java.time.LocalDate.of(1990, 1, 1);
	public static final java.util.List<Integer> TAX_YEARS = java.util.List.of(2025, 2026);
	public static final int TAX_START_MONTH = 4;
	public static final java.math.BigDecimal TAX_AMOUNT_MAX = new java.math.BigDecimal("10000000000");
	public static final java.math.BigDecimal TAX_CAP_80C = new java.math.BigDecimal("150000");
	public static final java.math.BigDecimal TAX_CAP_80D = new java.math.BigDecimal("100000");
	public static final java.math.BigDecimal TAX_CAP_80CCD1B = new java.math.BigDecimal("50000");
	public static final java.math.BigDecimal TAX_CAP_HOME_LOAN = new java.math.BigDecimal("200000");
	public static final java.math.BigDecimal TAX_ADVANCE_MIN = new java.math.BigDecimal("10000");
	public static final int[] TAX_ADVANCE_PERCENT = { 15, 45, 75, 100 };
	public static final int[] TAX_ADVANCE_MONTHS = { 6, 9, 12, 3 };
	public static final int TAX_EQUITY_LONG_MONTHS = 12;
	public static final String TAX_CLASS_INDIAN_EQUITY = "indian_equity";
	public static final String TAX_TERM_LONG = "long";
	public static final String TAX_TERM_SHORT = "short";
	public static final String TAX_TERM_UNKNOWN = "unknown";

	// Passkeys (WebAuthn): another way to sign in. Origins are the only sites a passkey may be made or used on; the challenge lives 5 minutes and is used once.
	public static final String PASSKEYS_BASE = "/wealth-service/api/v1/passkeys";
	public static final String PASSKEY_REGISTER_START = "/register/start";
	public static final String PASSKEY_REGISTER_FINISH = "/register/finish";
	public static final String PASSKEY_LOGIN_START = "/login/start";
	public static final String PASSKEY_LOGIN_FINISH = "/login/finish";
	public static final String PASSKEY_LIST = "/list";
	public static final String PASSKEY_REMOVE = "/remove";
	public static final java.util.List<String> PASSKEY_ORIGINS = java.util.List.of("https://wealthapp-pro.vercel.app", "http://localhost:3000");
	public static final String PASSKEY_RP_NAME = "Portfolio";
	public static final String PASSKEY_KEY_PREFIX = "passkey:";
	public static final int PASSKEY_CHALLENGE_SECONDS = 300;
	public static final int PASSKEY_MAX_PER_USER = 10;
	public static final int PASSKEY_LABEL_MAX = 40;
	public static final int PASSKEY_HANDLE_BYTES = 32;
	public static final int OFFER_TITLE_MAX = 120;
	public static final int OFFER_WORD_MAX = 40;
	public static final int OFFER_WORDS_MAX = 20;
	public static final int OFFER_GROUP_MAX = 40;
	public static final int OFFER_NOTES_MAX = 500;
	public static final int OFFER_CYCLE_DAY_MAX = 28;
	public static final java.math.BigDecimal OFFER_AMOUNT_LIMIT = new java.math.BigDecimal("1000000000");

	// Zerodha (Kite Connect): the user's own connection, the paths called at Zerodha, its demat account and where the user signs in.
	public static final String ZERODHA = "zerodha";
	public static final String ZERODHA_BASE = "/wealth-service/api/v1/zerodha";
	public static final String ZERODHA_SESSION = "/session";
	public static final String ZERODHA_SESSION_PATH = "/session/token";
	public static final String ZERODHA_HOLDINGS_PATH = "/portfolio/holdings";
	public static final String ZERODHA_MARGINS_PATH = "/user/margins";
	public static final String ZERODHA_LOGIN_URL = "https://kite.zerodha.com/connect/login?v=3&api_key=";
	public static final String ZERODHA_ACCOUNT_KEY = "zerodha-demat";
	public static final String ZERODHA_BANK_NAME = "Zerodha";
	public static final String ZERODHA_CASH_NOTE = "Zerodha funds: available cash";
	public static final int ZERODHA_TOKEN_MAX = 100;
	// Zerodha ends every sign-in at this hour (India time) the next morning.
	public static final int ZERODHA_SESSION_END_HOUR = 6;

	// Upstox: the user's own connection, the paths called at Upstox, its demat account and where the user signs in. Upstox ends every sign-in at 3:30 (India time) the next morning.
	public static final String UPSTOX = "upstox";
	public static final String UPSTOX_BASE = "/wealth-service/api/v1/upstox";
	public static final String UPSTOX_SESSION = "/session";
	public static final String UPSTOX_SESSION_PATH = "/v2/login/authorization/token";
	public static final String UPSTOX_TOTP_PATH = "/v2/totp-login/authorization/token";
	public static final long UPSTOX_AUTO_RETRY_MILLIS = 30 * 60_000L;
	public static final String UPSTOX_HOLDINGS_PATH = "/v2/portfolio/long-term-holdings";
	public static final String UPSTOX_TRADES_PATH = "/v2/charges/historical-trades";
	public static final String UPSTOX_MARGINS_PATH = "/v2/user/get-funds-and-margin?segment=SEC";
	public static final String UPSTOX_LOGIN_URL = "https://api.upstox.com/v2/login/authorization/dialog?response_type=code&client_id=";
	public static final String UPSTOX_ACCOUNT_KEY = "upstox-demat";
	public static final String UPSTOX_BANK_NAME = "Upstox";
	public static final String UPSTOX_CASH_NOTE = "Upstox funds: available cash";
	public static final int UPSTOX_TOKEN_MAX = 200;
	public static final int UPSTOX_REDIRECT_MAX = 300;
	public static final int UPSTOX_SESSION_END_HOUR = 3;
	public static final int UPSTOX_SESSION_END_MINUTE = 30;
	public static final String PROFILE_SAVE = "/profile/save";
	public static final String PASSWORD_CHANGE = "/password/change";
	public static final String ACCOUNT_DELETE = "/account/delete";
	public static final int PROFILE_NAME_MAX = 60;
	public static final int PROFILE_UPI_MAX = 60;
	public static final java.util.List<String> PROFILE_DATE_FORMATS = java.util.List.of("short", "numeric", "iso");
	public static final String GEMINI_PROVIDER = "gemini";
	public static final String GEMINI_MODEL = "gemini-2.5-flash";
	public static final int AI_TEXT_MAX = 60_000;
	public static final int AI_ROWS_MAX = 500;
	public static final int AI_STATEMENTS_PER_READ = 6;
	public static final String STATEMENT_OPENED = "opened";
	public static final String STATEMENT_LOCKED = "locked";
	public static final String STATEMENT_FAILED = "failed";
	public static final String STATEMENT_ORIGIN_GMAIL = "gmail";
	public static final String STATEMENT_ORIGIN_UPLOAD = "upload";
	public static final String STATEMENT_UPLOAD_REF = "upload:";
	public static final int STATEMENT_FILE_NAME_MAX = 200;
	public static final int STATEMENT_PASSWORD_MAX = 100;
	// Statement PDFs from these senders (never a duplicate copy); {days} is how far back, set in Connections > Common. Opened in memory only.
	public static final String GMAIL_STATEMENT_QUERY = "has:attachment filename:pdf subject:statement -subject:duplicate newer_than:{days}d (from:noreply@slice.bank.in "
			+ "OR from:roar@unitybank.co.in OR from:customercommunication@unitybank.co.in OR from:Emailstatements.cards@hdfcbank.bank.in "
			+ "OR from:noreply-estatement@alerts.bankofindia.bank.in)";
	public static final String GMAIL_DAYS_TOKEN = "{days}";
	// Defaults and limits for the three numbers: statement days and mails a read, and alert days.
	public static final int GMAIL_STATEMENT_DAYS_DEFAULT = 180;
	public static final int GMAIL_STATEMENT_MAX_DEFAULT = 40;
	public static final int GMAIL_ALERT_DAYS_DEFAULT = 35;
	public static final int GMAIL_DAYS_MIN = 7;
	public static final int GMAIL_DAYS_MAX = 730;
	public static final int GMAIL_MAILS_MIN = 1;
	public static final int GMAIL_MAILS_MAX = 100;
	public static final String GMAIL_FETCH = "/fetch";
	public static final String GMAIL_SYNC_START = "/sync-start";
	public static final String GMAIL_SYNC_STATUS = "/sync-status";
	// The background read: its kinds and stages (they are the values of the check constraints of 0078), and how long it may stay silent before it counts as stopped.
	public static final String SYNC_KIND_ALERTS = "alerts";
	public static final String SYNC_KIND_STATEMENTS = "statements";
	public static final String SYNC_KIND_ALL = "all";
	public static final String SYNC_QUEUED = "queued";
	public static final String SYNC_READING_ALERTS = "reading_alerts";
	public static final String SYNC_READING_STATEMENTS = "reading_statements";
	public static final String SYNC_DONE = "done";
	public static final String SYNC_FAILED = "failed";
	public static final String SYNC_IDLE = "idle";
	public static final int SYNC_STALE_SECONDS = 300;
	public static final int SYNC_HEARTBEAT_SECONDS = 30;
	public static final int SYNC_WORKERS = 2;
	// WEALTH_SYNC_ROLE: all (one BSS does everything), api (only queues reads), worker (only runs queued reads)
	public static final String SYNC_ROLE_ALL = "all";
	public static final String SYNC_ROLE_API = "api";
	public static final String SYNC_ROLE_WORKER = "worker";
	public static final int SYNC_POLL_SECONDS = 10;
	// A Gmail read that fails for a moment (a dropped connection, Google busy) is tried again in the background after each of these pauses, so the user does not have to press the button again.
	public static final int[] SYNC_RETRY_PAUSE_SECONDS = { 20, 60, 120 };
	public static final String GMAIL_PENDING = "/pending";
	public static final String GMAIL_REVIEW = "/review";
	// Only the transaction alerts are searched (never OTP or service mails), from the last {days} days (set in Connections > Common), at most 100 a read. A mail is read once: its id is the transaction's external_ref.
	public static final String GMAIL_ALERT_QUERY = "((from:alerts@hdfcbank.bank.in subject:(debited OR \"UPI txn\" OR \"payment was made\")) "
			+ "OR (from:noreply@slice.bank.in subject:(debited OR received OR spent)) "
			+ "OR (from:({others}) subject:(debited OR credited OR debit OR credit OR alert OR transaction OR txn OR upi OR spent OR received OR withdrawn OR payment OR purchase))) newer_than:{days}d";
	// Replaced by the other Indian bank sender domains (BankAlertParser.BANK_DOMAINS).
	public static final String GMAIL_OTHERS_TOKEN = "{others}";
	public static final int GMAIL_FETCH_MAX = 100;
	// Every mail from the two bank senders (any subject), used only to list the subject lines of the ones the alert search did not take: at most 20 looked at, 10 shown, 120 characters each.
	public static final String GMAIL_SENDER_QUERY = "(from:alerts@hdfcbank.bank.in OR from:noreply@slice.bank.in OR from:({others})) newer_than:{days}d";
	public static final int GMAIL_UNREAD_LOOK_MAX = 20;
	public static final int GMAIL_UNREAD_SHOWN = 10;
	public static final int GMAIL_UNREAD_LENGTH = 120;
	public static final String GMAIL_REF_PREFIX = "gmail:";
	public static final String GMAIL_CATEGORY = "Bank alert";
	public static final String GMAIL_ACCEPT = "accept";
	public static final String GMAIL_DISMISS = "dismiss";
	// gmail: the Google client in the main and common tables. gmail-user: each user's mailbox token in the user table.
	public static final String GMAIL_APP = "gmail";
	public static final String GMAIL_USER = "gmail-user";
	// youtube-app: a Google client of its own for Connect with Google on a video channel, in the common table. None saved = Gmail's client is used.
	public static final String YOUTUBE_APP = "youtube-app";
	// A user may connect up to this many Gmail mailboxes. The first is GMAIL_USER, the others GMAIL_USER-2 to GMAIL_USER-5 (one provider row each, migration 0086). The user-level data
	// (statement passwords, the timed read switch, what the last read found, where a read is) stays on the first.
	public static final int GMAIL_MAILBOX_MAX = 5;
	public static final String GMAIL_TEST_MAILBOX = "/test-mailbox";
	public static final String GMAIL_DISCONNECT_MAILBOX = "/disconnect-mailbox";
	public static final String GMAIL_CALLBACK_PATH = "/my-connections/gmail/callback";
	public static final int GMAIL_VALUE_MAX_LENGTH = 200;
	public static final int GMAIL_REDIRECT_MAX_LENGTH = 300;
	public static final int GMAIL_CODE_MAX_LENGTH = 2000;
	public static final long GMAIL_STATE_MINUTES = 10;
	public static final String BROKER_ACCOUNT_KEY = "angel-one-demat";
	public static final String BROKER_BANK_NAME = "Angel One";
	public static final String BROKER_ACCOUNT_NAME = "Demat";
	public static final String BROKER_SUBTYPE = "demat_equity";
	public static final String BROKER_PRICE_SOURCE = "angel-one";
	// Price history: Angel One daily closes, stored in wealth_instrument_prices under their own source name, one row per trading day stamped 15:30 IST (the close).
	public static final String BROKER_PRICE_SOURCE_EOD = "angel-one-eod";
	// Stock evidence: NSE-filed financial statements stored in wealth_stock_advisor_research_sources, shared by every run.
	public static final String EVIDENCE_BASE = "/wealth-service/api/v1/advisor/evidence";
	public static final String EVIDENCE_COLLECT = "/collect";
	public static final String EVIDENCE_STATUS = "/status";
	public static final String EVIDENCE_LIST = "/list";
	public static final long EVIDENCE_PAUSE_MILLIS = 500L;
	public static final int EVIDENCE_MAX_STOCKS = 100;
	public static final String SOURCE_TYPE_STATEMENT = "financial_statement";
	public static final String SOURCE_PUBLISHER_NSE = "NSE";
	public static final String SOURCE_VERIFIED = "verified";
	public static final String SOURCE_UNVERIFIED = "unverified";
	public static final String SOURCE_TYPE_ANNOUNCEMENT = "corporate_announcement";
	public static final String SOURCE_TYPE_NEWS = "news";
	public static final String ADVISOR_BASE = "/wealth-service/api/v1/advisor/stocks";
	public static final String ADVISOR_LIST = "/list";
	public static final String ADVISOR_RUN = "/run";
	public static final String ADVISOR_RUN_ALL = "/run-all";
	public static final String ADVISOR_DETAIL = "/detail";
	public static final String ADVISOR_SCORECARD = "/scorecard";
	public static final String ADVISOR_DISCOVER = "/discover";
	public static final String AI_AGENT_PROVIDER = "ai-agent";
	public static final int ADVISOR_STEPS = 27;
	public static final int ADVISOR_MAX_FAILURES = 8;
	public static final long ADVISOR_MAX_MILLIS = 30L * 60L * 1000L;
	// A run nobody has moved for this many minutes has lost its driver (this server restarted); one server takes the same run up again this many times at most.
	public static final int ADVISOR_STALLED_MINUTES = 3;
	public static final int ADVISOR_MAX_RESUMES = 3;
	// A completed BUY/HOLD/SELL call is judged against the stock's own move (no index price is stored): within this band either side counts as HOLD being right; a stored price within this
	// many days of the target day is close enough to use; a call still unmatched this many days past its target day is marked invalid (not retried forever) instead of staying pending.
	public static final double PREDICTION_BAND_PCT = 5.0;
	public static final int PREDICTION_PRICE_TOLERANCE_DAYS = 5;
	public static final int PREDICTION_GRACE_DAYS = 10;
	public static final int PREDICTION_EVALUATE_BATCH_MAX = 100;
	public static final String SOURCE_TYPE_TECHNICAL = "technical_indicator";
	public static final int TECHNICAL_MIN_CLOSES = 50;
	public static final int TECHNICAL_MAX_AGE_DAYS = 7;
	public static final int ANNOUNCEMENT_FIRST_DAYS = 120;
	// How many filed documents are read for a share: before its debate, and in the daily collection of all held shares. A document over the size limit is not opened.
	public static final int FILINGS_READ_ONE_SHARE = 6;
	public static final int FILINGS_READ_DAILY = 2;
	public static final int FILING_MAX_BYTES = 4 * 1024 * 1024;
	public static final String SOURCE_TYPE_SHAREHOLDING = "shareholding_pattern";
	public static final String SOURCE_TYPE_BOARD_MEETING = "board_meeting";
	public static final String SOURCE_TYPE_SEGMENTS = "segment_results";
	public static final int BOARD_MEETING_BACK_DAYS = 30;
	public static final int BOARD_MEETING_AHEAD_DAYS = 120;
	public static final int TECHNICAL_YEAR_CLOSES = 252;
	// two neighbouring closes this many times apart are prices of two different shares (a split, bonus or demerger), not a day's move
	public static final double TECHNICAL_BREAK_TIMES = 1.8;
	public static final int BOLLINGER_PERIOD = 20;
	public static final double BOLLINGER_WIDTH = 2.0;
	public static final String BROKER_HISTORY = "/history";
	public static final String BROKER_HISTORY_STATUS = "/history-status";
	// About five years of daily closes (Angel One gives up to 2000 days of daily candles in one call).
	public static final int BROKER_HISTORY_DAYS = 1825;
	// A stock whose first stored close is more than this many days after the start of the window is asked once for its older days.
	public static final int BROKER_HISTORY_BACKFILL_GAP_DAYS = 14;
	public static final int BROKER_HISTORY_MAX_STOCKS = 100;
	// A stock with fewer closes than this is fetched in full again; one with at least this many only gets the days after its newest close.
	public static final int BROKER_HISTORY_MIN_DAYS = 200;
	// A top-up reads this many stored days again: when a close differs by more than this part, the source re-priced its history (a split or bonus) and all of it is read again.
	public static final int BROKER_HISTORY_OVERLAP_DAYS = 7;
	public static final double BROKER_HISTORY_REPRICED = 0.03;
	// a step this large inside the stored closes is looked into once: the history is read again in full
	public static final double BROKER_HISTORY_STEP_TIMES = 1.3;
	public static final String PRICE_REPRICED_REASON = "Not in the history the source gives after a split, bonus or demerger";
	public static final long BROKER_HISTORY_PAUSE_MILLIS = 3_000L;
	public static final long[] BROKER_HISTORY_RETRY_PAUSES_MILLIS = { 10_000L, 20_000L, 40_000L, 60_000L };
	public static final int MARKET_CLOSE_STAMP_HOUR = 15;
	public static final int MARKET_CLOSE_STAMP_MINUTE = 30;
	public static final int MARKET_FINAL_HOUR = 15;
	public static final int MARKET_FINAL_MINUTE = 45;
	public static final int PRICE_INSERT_CHUNK = 500;
	public static final String BROKER_LOCK = "wealth:broker-fetch:lock";
	public static final String BROKER_ZONE = "Asia/Kolkata";
	// Stock list: Angel One's public instrument master (a big JSON array, equities only are kept), refreshed when the stored list is older than a day; one attempt an hour at most.
	public static final String STOCK_LIST_URL = "https://margincalculator.angelone.in/OpenAPI_File/files/OpenAPIScripMaster.json";
	public static final String STOCKS_BASE = "/wealth-service/api/v1/stocks";
	public static final String STOCKS_SEARCH = "/search";
	public static final int STOCK_SEARCH_LIMIT = 50;
	public static final int STOCK_QUERY_MAX = 40;
	public static final int STOCK_REFRESH_HOURS = 20;
	public static final int STOCK_RETRY_MINUTES = 60;
	public static final int STOCK_MIN_LISTED = 1000;
	public static final int STOCK_MAX_LISTED = 20000;
	public static final int STOCK_BATCH = 500;
	public static final String USAGE_STOCK_LIST = "scrip-master";
	public static final String INTERNAL_BROKER_BASE = "/wealth-service/api/v1/internal/broker";
	public static final String INTERNAL_BROKER_SYNC_DUE = "/sync-due";
	// The BFF calls the tick once a minute; the lock only stops a second instance running the same tick.
	public static final int BROKER_TICK_LOCK_SECONDS = 50;
	// One user fetch handed to Kafka: claimed in Redis so the next tick does not send it again; a failing user waits 1, 2, 4 then 8 minutes before the next try.
	public static final String BROKER_USER_CLAIM = "wealth:broker-fetch:user:";
	public static final String BROKER_USER_FAILS = "wealth:broker-fetch:fails:";
	public static final int BROKER_USER_CLAIM_SECONDS = 90;
	public static final int BROKER_USER_BACKOFF_MAX_MINUTES = 8;
	public static final int BROKER_WORKERS = 3;
	// Fetch window, IST on weekdays: 09:15 to 15:30 (market hours).
	public static final int BROKER_WINDOW_OPEN_MINUTE = 9 * 60 + 15;
	public static final int BROKER_WINDOW_CLOSE_MINUTE = 15 * 60 + 30;
	public static final int BROKER_INTERVAL_DEFAULT = 10;
	public static final int[] BROKER_INTERVALS = { 1, 5, 10, 15, 30, 60 };
	// A tick lands a few seconds before the saved fetch time reaches the interval; this much early still counts as due.
	public static final long BROKER_DUE_TOLERANCE_MILLIS = 30_000L;
	// Holiday guard: identical holdings in this many runs spanning this long stop the user's fetch for the rest of the day.
	public static final int BROKER_UNCHANGED_RUNS = 3;
	public static final long BROKER_UNCHANGED_MILLIS = 30L * 60_000L;
	public static final long REDIS_RETRY_MILLIS = 10_000;
	public static final int NEXUS_LOCAL_MAX_ENTRIES = 10_000;
	// Nexus read cache (rules 10): fresh under the refresh time, stale after it (a refresh is requested), gone after the expiry.
	public static final int NEXUS_REFRESH_DEFAULT_SECONDS = 10;
	public static final int NEXUS_REFRESH_MIN_SECONDS = 5;
	public static final int NEXUS_REFRESH_MAX_SECONDS = 60;
	public static final int NEXUS_READ_EXPIRY_SECONDS = 300;
	public static final int NEXUS_LOCK_SECONDS = 5;
	public static final int NEXUS_HARD_REFRESH_SECONDS = 5;
	public static final String NEXUS_KEY_PREFIX = "wealth:nexus-";
	public static final String NEXUS_LOCK_PREFIX = "wealth:nexus-lock:";
	public static final String NEXUS_HARD_PREFIX = "wealth:nexus-hard:";
	public static final String NEXUS_READ_ACCOUNTS = "accounts-overview";
	public static final String NEXUS_READ_INVESTMENTS = "investments";
	public static final String NEXUS_READ_PEOPLE = "people";
	// Kept for hours, one copy a day: dropped (their version moves) when the accounts, the transactions or the thing itself change.
	public static final int NEXUS_MEMO_ALERTS_INTEREST_HOURS = 4;
	public static final String NEXUS_READ_ALERTS = "bill-alerts";
	public static final String NEXUS_READ_INTEREST = "interest-view";
	// Rewards screen: 9 aggregate queries per open; kept 2 minutes, dropped when transactions, accounts or offers change.
	public static final String NEXUS_READ_REWARDS = "rewards-view";
	public static final int NEXUS_MEMO_REWARDS_SECONDS = 120;
	// Reads kept for a short while (nexus remember): the account types, a role's menus, the dashboard summary.
	public static final String NEXUS_READ_SUBTYPES = "account-subtypes";
	public static final String NEXUS_READ_NAV = "nav";
	public static final int NEXUS_MEMO_SUBTYPES_SECONDS = 3600;
	public static final int NEXUS_MEMO_NAV_SECONDS = 120;
	public static final int NEXUS_MEMO_SUMMARY_SECONDS = 300;
	public static final int NEXUS_MEMO_VERSION_DAYS = 1;
	public static final String KAFKA_TOPIC_MONEY = "wealth.money-events";
	public static final String KAFKA_HEADER_EVENT = "eventType";
	public static final String KAFKA_HEADER_FAILED_TOPIC = "failedTopic";
	public static final String KAFKA_HEADER_FAILED_ERROR = "failedError";
	public static final String KAFKA_EVENT_CACHE_REFRESH = "cache.refresh";
	public static final String KAFKA_EVENT_GMAIL_SYNC = "gmail.sync";
	public static final String KAFKA_EVENT_BROKER_SYNC = "broker.sync";
	public static final String KAFKA_GROUP_NEXUS = "wealth-nexus";
	public static final int KAFKA_SEND_TIMEOUT_MS = 3000;
	public static final long KAFKA_POLL_MILLIS = 1000;
	public static final long KAFKA_RETRY_MILLIS = 10_000;
	// The pause after a failed connect doubles this many times (10 s, 20 s, 40 s) and then stays.
	public static final int KAFKA_RETRY_DOUBLINGS = 2;
	public static final long KAFKA_CONSUMER_ALIVE_MILLIS = 15_000;
	// How often a consumer asks its cluster which of the wanted topics exist.
	public static final long KAFKA_TOPIC_CHECK_MILLIS = 60_000;
	// The client waits 1 s, then up to 30 s, between reconnects to an unreachable broker (the default 50 ms floods the log); a poll may take up to 5 minutes.
	public static final int KAFKA_RECONNECT_BACKOFF_MS = 1000;
	public static final int KAFKA_RECONNECT_BACKOFF_MAX_MS = 30_000;
	public static final int KAFKA_MAX_POLL_INTERVAL_MS = 300_000;
	// After this many sends in a row fail, publish says false at once for the pause (no 3 s wait on a request thread).
	public static final int KAFKA_BREAKER_FAILURES = 2;
	public static final long KAFKA_BREAKER_PAUSE_MILLIS = 30_000;
	public static final String INSTRUMENT_CLASS_INDIAN_EQUITY = "indian_equity";
	public static final String INSTRUMENT_UNIT_SHARE = "share";

	// Mutual funds: the statement (CAS) import, the account the funds are kept in and the daily NAV from AMFI's public list.
	public static final String INSTRUMENT_CLASS_MUTUAL_FUND = "indian_mutual_fund";
	public static final String INSTRUMENT_UNIT_UNIT = "unit";
	public static final String SUBTYPE_MUTUAL_FUND = "mutual_fund";
	public static final String FUNDS_ACCOUNT_KEY = "mutual-funds";
	public static final String FUNDS_BANK_NAME = "Mutual funds";
	public static final String FUNDS_ACCOUNT_NAME = "CAMS and KFintech statement";
	public static final String PRICE_SOURCE_CAS = "cas";
	public static final String PRICE_SOURCE_AMFI = "amfi";
	public static final String AMFI_NAV_URL = "https://www.amfiindia.com/spages/NAVAll.txt";
	public static final String PRICE_SOURCE_YAHOO = "yahoo";
	public static final String YAHOO_SUFFIX_NSE = ".NS";
	public static final String YAHOO_SUFFIX_BSE = ".BO";

	// Manually entered US shares, US ETFs and precious metal (Paytm digital gold/silver): none of these come from a broker, so their price is fetched from Yahoo by itself.
	public static final String INSTRUMENT_CLASS_US_EQUITY = "us_equity";
	public static final String INSTRUMENT_CLASS_US_ETF = "us_etf";
	public static final String INSTRUMENT_CLASS_PRECIOUS_METAL = "precious_metal";
	// COMEX gold and silver futures (USD per troy ounce) and the USD/INR rate, all on Yahoo; a gram is 1/31.1034768 of a troy ounce.
	public static final String YAHOO_SYMBOL_GOLD_FUTURES = "GC=F";
	public static final String YAHOO_SYMBOL_SILVER_FUTURES = "SI=F";
	public static final String YAHOO_SYMBOL_USD_INR = "INR=X";
	public static final java.math.BigDecimal GRAMS_PER_TROY_OUNCE = new java.math.BigDecimal("31.1034768");
	public static final String EXCHANGE_BSE = "BSE";
	public static final String EXCHANGE_NSE = "NSE";
	public static final String BROKER_EQUITY_SUFFIX = "-EQ";
	public static final String API_USAGE_BASE = "/wealth-service/api/v1/advisor/api-usage";
	public static final String API_USAGE_LIST = "/list";
	public static final String JVM_BASE = "/wealth-service/api/v1/system/jvm";
	public static final String JVM_STATUS = "/status";
	public static final String JVM_COMPACT = "/compact";
	public static final String ORDER_BLOCK_BASE = "/wealth-service/api/v1/investments/order-blocks";
	public static final String ORDER_BLOCK_SCAN = "/scan";
	public static final String ORDER_BLOCK_BOARD = "/board";
	public static final String INTERNAL_ORDER_BLOCK_BASE = "/wealth-service/api/v1/internal/order-blocks";
	public static final String INTERNAL_ORDER_BLOCK_RUN_DUE = "/run-due";
	public static final String ORDER_BLOCK_LOCK_PREFIX = "wealth:order-blocks:";
	public static final String MOVIE_BASE = "/wealth-service/api/v1/movies";
	public static final String MOVIE_LIST = "/list";
	public static final String MOVIE_ACTION = "/action";
	public static final String MOVIE_ACTION_ARCHIVE = "archive";
	public static final String MOVIE_ACTION_RESTORE = "restore";
	public static final String MOVIE_ACTION_DELETE = "delete";
	public static final String MOVIE_STATUS_READY = "ready";
	public static final String MOVIE_STATUS_ARCHIVED = "archived";
	public static final String MOVIE_STATUS_FAILED = "failed";
	public static final long MOVIE_MAX_FILE_BYTES = 5L * 1024 * 1024 * 1024;
	public static final long MOVIE_QUOTA_BYTES = 40L * 1024 * 1024 * 1024;
	public static final long MOVIE_FREE_FLOOR_BYTES = 2L * 1024 * 1024 * 1024;
	public static final long MOVIE_MAX_CHUNK_BYTES = 64L * 1024 * 1024;
	public static final String MOVIE_UPLOAD_START = "/upload/start";
	public static final String MOVIE_FILE_BASE = "/wealth-service/api/v1/movie-files";
	public static final String MOVIE_FILE_CHUNK = "/{id}/chunk";
	public static final String MOVIE_FILE_STREAM = "/{id}/stream";
	public static final String MOVIE_TICKET = "/ticket";
	public static final String MOVIE_UPLOAD_LINK = "/upload/link";
	public static final String MOVIE_PARTY_LIST = "/party/list";
	public static final String MOVIE_PARTY_CREATE = "/party/create";
	public static final String MOVIE_PARTY_JOIN = "/party/join";
	public static final String MOVIE_PARTY_STATE = "/party/state";
	public static final String MOVIE_PARTY_CONTROL = "/party/control";
	public static final String MOVIE_PARTY_CLOSE = "/party/close";
	public static final String MOVIE_PARTY_SIGNAL = "/party/signal";
	public static final int MOVIE_SIGNAL_MAX_PENDING = 100;
	public static final int MOVIE_SIGNAL_MAX_CHARS = 8000;
	public static final String MENU_MOVIES = "movies";
	public static final String MENU_PARTY_WATCH = "party-watch";
	public static final int MOVIE_PARTY_MAX_GUESTS = 3;
	public static final String MOVIE_SCOPE_UPLOAD = "upload";
	public static final String MOVIE_SCOPE_WATCH = "watch";
	public static final String MOVIE_SCOPE_DOWNLOAD = "download";
	public static final String MOVIE_TYPE_YOUTUBE = "video/x-youtube";
	public static final long MOVIE_STREAM_SLICE_BYTES = 16L * 1024 * 1024;
	public static final String MOVIE_UPLOAD_COMPLETE = "/upload/{id}/complete";
	public static final String MOVIE_STATUS_UPLOADING = "uploading";
	public static final String DISCOVER2_BASE = "/wealth-service/api/v1/discover2";
	public static final String DISCOVER2_LIST = "/list";
	public static final String INTERNAL_DISCOVER2_BASE = "/wealth-service/api/v1/internal/discover2";
	public static final String INTERNAL_DISCOVER2_RUN_DUE = "/run-due";
	public static final String DISCOVER2_LOCK = "wealth:discover2:tick";
	public static final String MENU_DISCOVER2 = "ai-discover-2";
	public static final String DISCOVER2_SETTINGS_GET = "/settings/get";
	public static final String DISCOVER2_SETTINGS_UPDATE = "/settings/update";
	public static final String DISCOVER2_SETTINGS_RESET = "/settings/reset";
	public static final String DISCOVER2_SHORTLIST_KEY = "shortlist_size";
	public static final int DISCOVER2_SHORTLIST_MIN = 5;
	public static final int DISCOVER2_SHORTLIST_MAX = 100;
	public static final int DISCOVER2_SHORTLIST_DEFAULT = 30;
	// Video ideas: topics for the owner's explainer videos, gathered by the AI agent from the week's money news. Admin only.
	public static final String VIDEO_IDEAS_BASE = "/wealth-service/api/v1/video-ideas";
	public static final String VIDEO_IDEAS_VIEW = "/view";
	public static final String VIDEO_IDEAS_GATHER = "/gather";
	public static final String VIDEO_IDEAS_DECIDE = "/decide";
	public static final String VIDEO_IDEAS_ADD = "/add";
	// Which of the user's channels a Video ideas call is about; none sent = the first.
	public static final String VIDEO_IDEAS_CHANNEL_PARAM = "channelId";
	public static final String VIDEO_IDEAS_CHANNELS = "/channels";
	public static final String VIDEO_IDEAS_CHANNEL_SAVE = "/channels/save";
	// The channel's kept YouTube sign-in: ask Google whether it still works, or forget it.
	public static final String VIDEO_IDEAS_CHANNEL_YOUTUBE_CHECK = "/channels/youtube/check";
	public static final String VIDEO_IDEAS_CHANNEL_YOUTUBE_FORGET = "/channels/youtube/forget";
	// Removes a channel with all that hangs on it; without the channel's own name it only says what would go.
	public static final String VIDEO_IDEAS_CHANNEL_REMOVE = "/channels/remove";
	public static final String VIDEO_IDEAS_CHANNEL_YOUTUBE_CONNECT_URL = "/channels/youtube/connect-url";
	public static final String VIDEO_IDEAS_CHANNEL_YOUTUBE_CONNECT_FINISH = "/channels/youtube/connect-finish";
	// A channel's own blog: connect it with Google, choose the blog, switch it on, its posts, check and forget the sign-in.
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_CONNECT_URL = "/channels/blog/connect-url";
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_CONNECT_FINISH = "/channels/blog/connect-finish";
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_SET = "/channels/blog/set";
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_BLOGS = "/channels/blog/blogs";
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_POSTS = "/channels/blog/posts";
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_CHECK = "/channels/blog/check";
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_FORGET = "/channels/blog/forget";
	// Starts the app's own SEO run for a channel's blog now.
	public static final String VIDEO_IDEAS_CHANNEL_BLOG_SEO = "/channels/blog/seo";
	// AI keys and guides (admin), and the one public call an AI makes with its key.
	public static final String VIDEO_IDEAS_AI_KEYS = "/ai-keys";
	public static final String VIDEO_IDEAS_AI_KEY_CREATE = "/ai-keys/create";
	public static final String VIDEO_IDEAS_AI_KEY_REVOKE = "/ai-keys/revoke";
	public static final String VIDEO_IDEAS_AI_KEY_REMOVE = "/ai-keys/remove";
	public static final String VIDEO_IDEAS_AI_KEY_CALLS = "/ai-keys/calls";
	public static final String VIDEO_IDEAS_GUIDES = "/guides";
	public static final String VIDEO_IDEAS_GUIDE_SAVE = "/guides/save";
	public static final String VIDEO_IDEAS_GUIDE_RESTORE = "/guides/restore";
	public static final String AI_KEY_BASE = "/wealth-service/api/v1/ai-key";
	public static final String AI_KEY_CALL = "/call";
	// Render laptops: the owner's screen (under video ideas) and the one call a laptop makes with its key.
	public static final String VIDEO_IDEAS_RENDER = "/render-laptops";
	public static final String VIDEO_IDEAS_RENDER_CREATE = "/render-laptops/create";
	public static final String VIDEO_IDEAS_RENDER_REVOKE = "/render-laptops/revoke";
	public static final String VIDEO_IDEAS_RENDER_REMOVE = "/render-laptops/remove";
	public static final String VIDEO_IDEAS_RENDER_CLOUD = "/render-laptops/cloud";
	public static final String VIDEO_IDEAS_CHARACTERS = "/characters";
	// Under AI_KEY_BASE, which is already public.
	public static final String RENDER_KEY_CALL = "/render";
	public static final String INTERNAL_VIDEO_IDEAS_BASE = "/wealth-service/api/v1/internal/video-ideas";
	public static final String INTERNAL_VIDEO_IDEAS_RUN_DUE = "/run-due";
	// The Rupee Basics blog, read inside the app. The owner's laptop sends the posts. Admin only.
	public static final String BLOG_BASE = "/wealth-service/api/v1/blog";
	public static final String BLOG_VIEW = "/view";
	public static final String BLOG_POST = "/post";

	// Public, no sign-in: the menus given to the role blog and their pages. OPEN_MENUS is the whole list of menus that may ever be public, whatever the role holds.
	public static final String OPEN_BASE = "/wealth-service/api/v1/open";
	public static final String OPEN_MENU = "/menu";
	public static final String OPEN_BANK_RATES = "/bank-rates";
	public static final String OPEN_ROLE = "blog";
	public static final String OPEN_MENU_BANK_RATES = "bank-rates";
	public static final java.util.Set<String> OPEN_MENUS = java.util.Set.of(OPEN_MENU_BANK_RATES, "vda-report");
	public static final String OPEN_RATE_KEY = "openview:";
	public static final long OPEN_IP_LIMIT = 600;
	public static final long OPEN_WINDOW_SECONDS = 3600;
	// The connection that holds the YouTube Data API key (Video ideas: what people watch).
	public static final String YOUTUBE_PROVIDER = "youtube-data";
	// the four kinds of API usage: our BSS APIs, our BFF APIs (reported by the BFF), the third-party APIs we call, and the scheduled jobs
	public static final String USAGE_BSS = "bss";
	public static final String USAGE_BFF = "bff";
	public static final String USAGE_EXTERNAL = "external";
	public static final String USAGE_JOB = "job";
	public static final String INTERNAL_USAGE_BASE = "/wealth-service/api/v1/internal/usage";
	public static final String INTERNAL_USAGE_RECORD = "/record";
	public static final int USAGE_BATCH_MAX = 500;
	public static final int USAGE_NAME_MAX = 200;
	public static final long USAGE_COUNT_MAX = 1_000_000_000L;
	public static final String USAGE_JOB_BROKER_FETCH = "broker-fetch";
	public static final String USAGE_UNMATCHED = "UNMATCHED";
	// usage by user: "-" in memory and Redis, the all-zero id in the table, means no user; the request value "me" is the caller
	public static final String USAGE_NO_USER = "-";
	public static final String USAGE_NO_USER_ID = "00000000-0000-0000-0000-000000000000";
	public static final String USAGE_USER_ME = "me";
	public static final String USAGE_KEY_PREFIX = "wealth:usage:";
	public static final String USAGE_PENDING_KEY = "wealth:usage:pending";
	public static final int USAGE_DAYS_DEFAULT = 7;
	public static final int USAGE_DAYS_MAX = 30;
	public static final int USAGE_KEEP_DAYS = 8;
	public static final int USAGE_BUFFER_MAX = 50_000;
	// every 5 seconds the counts held in memory are added to Redis; every 5 minutes they are saved to the database
	public static final long USAGE_DRAIN_MILLIS = 5_000;
	public static final String USAGE_SAVE_CRON = "0 */5 * * * *";
	public static final int FETCH_NOTE_MAX_LENGTH = 200;
	public static final int EXTRA_VALUE_MAX_LENGTH = 100;
	public static final int PROVIDER_LABEL_MAX_LENGTH = 60;
	public static final int PROVIDER_PRIORITY_MAX = 99;
	public static final int PROVIDER_KEY_MAX_LENGTH = 500;
	public static final int KEY_HINT_LENGTH = 4;

	public static final String FINVU_AA_BASE = "/wealth-service/api/v1/aa/finvu";
	public static final String FINVU_AA_CONFIG = "/config";
	public static final String FINVU_AA_CONSENT_REQUEST = "/consent/request";
	public static final String FINVU_AA_CONSENT_STATUS = "/consent/status";
	public static final String FINVU_AA_FI_REQUEST = "/fi/request";
	public static final String FINVU_AA_FI_STATUS = "/fi/status";
	public static final String FINVU_AA_FI_FETCH = "/fi/fetch";

	public static final String MENUS_BASE = "/wealth-service/api/v1/menus";
	public static final String MENUS_LIST = "/list";

	public static final String ROLE_USER = "user";
	public static final String ROLE_ADMIN = "admin";
	public static final String MENU_VIDEO_IDEAS = "video-ideas";
	public static final String MENU_BLOG = "blog";
	// A role has these only when they are ticked for it, never by default.
	public static final java.util.Set<String> MENUS_ONLY_WHEN_TICKED = java.util.Set.of(MENU_VIDEO_IDEAS, MENU_BLOG);
	// One sign-in shared with many people: it can never delete itself.
	public static final String ROLE_DEMO = "demo";
	// The menu keys of the screens that used to be admin only. A role that has the key may use that screen and its APIs (the admin always may); the keys are rows of wealth_menus.
	public static final String MENU_RECORDS = "records";
	public static final String MENU_CONNECTION_HEALTH = "connection-health";
	public static final String MENU_SETTINGS_MENUS = "settings-menus";
	public static final String MENU_SETTINGS_USERS = "settings-users";
	public static final String MENU_SETTINGS_PASSWORD = "settings-password";
	public static final String MENU_SETTINGS_CONNECTIONS = "settings-connections";
	public static final String MENU_SETTINGS_SMS_SENDERS = "settings-sms-senders";
	public static final String MENU_SETTINGS_API_USAGE = "settings-api-usage";
	public static final String MENU_SETTINGS_ENVIRONMENT = "settings-environment";
	public static final String MENU_SETTINGS_CLAUDE_WORK = "settings-claude-work";
	public static final String MENU_SETTINGS_JVM = "settings-jvm";
	public static final String MENU_ORDER_BLOCKS = "order-blocks";
	public static final String SESSION_VERSION_CLAIM = "sv";

	// Interest: the screen's routes, the nightly job's tick, the references of the income entries and the accrual's schedule.
	public static final String INTEREST_BASE = "/wealth-service/api/v1/interest";
	public static final String INTEREST_VIEW = "/view";
	public static final String INTEREST_ACCOUNT_UPDATE = "/accounts/update";
	public static final String INTERNAL_INTEREST_BASE = "/wealth-service/api/v1/internal/interest";
	public static final String INTERNAL_INTEREST_RUN_DUE = "/run-due";
	public static final String INTEREST_JOB_LOCK_PREFIX = "wealth:interest-job:";
	public static final int INTEREST_JOB_LOCK_HOURS = 20;
	// The nightly job's settings row, its admin routes and its deployed start time (02:00 IST): the accrual runs through yesterday.
	public static final String SETTING_JOB_INTEREST = "job_interest";
	public static final String ENV_INTEREST_JOBS_GET = "/jobs/interest/get";
	public static final String ENV_INTEREST_JOBS_UPDATE = "/jobs/interest/update";
	public static final String ENV_INTEREST_JOBS_RESET = "/jobs/interest/reset";
	public static final int INTEREST_JOB_DEFAULT_HOUR = 2;
	public static final int INTEREST_JOB_DEFAULT_MINUTE = 0;
	// The overall jobs switch.
	public static final String SETTING_JOB_ALL = "job_all";
	public static final String ENV_ALL_JOBS_GET = "/jobs/all/get";
	public static final String ENV_ALL_JOBS_UPDATE = "/jobs/all/update";
	public static final String USAGE_JOB_INTEREST = "interest-accrual";
	public static final String INTEREST_REF_MONTH = "interest-month:";
	public static final String INTEREST_REF_DAY = "interest-day:";
	public static final String INTEREST_REF_CREDIT = "interest-credit:";
	public static final String INTEREST_ENTRY_ONCE = "once";
	public static final String INTEREST_ENTRY_AMOUNT = "amount";
	public static final String INTEREST_ENTRY_MONTH = "month";
	public static final String INTEREST_RECORD_DAY = "day";
	public static final String INTEREST_RECORD_MONTH = "month";
	public static final String INTEREST_FREQ_DAILY = "daily";
	public static final String INTEREST_FREQ_ON_MATURITY = "on_maturity";
	public static final String INTEREST_PRODUCT_PREFIX = "my-";
	public static final String SUBTYPE_SAVINGS = "savings";
	public static final String SUBTYPE_CURRENT = "current";
	// An account of the user's own accrues from a balance up to 60 days old (changeable per account, 1 to 120); the engine's 2 days is for a product with a published rate.
	public static final int INTEREST_OWN_MAX_AGE_DAYS = 60;
	public static final int INTEREST_MAX_AGE_LIMIT = 120;
	// The days of the Interest by day chart and list.
	public static final int INTEREST_DAYS_SHOWN = 180;
	public static final int INTEREST_START_AHEAD_DAYS = 366;
	public static final long INTEREST_FD_AMOUNT_MAX = 10_000_000_000L;

	// Same limits and window as the Node login: 5 per email, 20 per IP, 15 minutes.
	public static final int LOGIN_EMAIL_LIMIT = 5;
	public static final int LOGIN_IP_LIMIT = 20;
	public static final int AUTH_IP_LIMIT = 20;
	public static final long AUTH_WINDOW_SECONDS = 900;
	public static final int EMAIL_MAX_LENGTH = 254;
	public static final int PASSWORD_MIN_LENGTH = 10;
	public static final int PASSWORD_MAX_LENGTH = 200;

	// Alerts and Subscriptions: the routes, how many days before its date an alert shows, and the limits of a subscription.
	public static final String BILLS_BASE = "/wealth-service/api/v1/bills";
	public static final String BILLS_ALERTS = "/alerts";
	public static final String BILLS_ALERT_CONFIRM = "/alerts/confirm";
	public static final String BILLS_ALERT_SKIP = "/alerts/skip";
	public static final String BILLS_SUBSCRIPTIONS = "/subscriptions";
	public static final String BILLS_SUBSCRIPTION_SAVE = "/subscriptions/save";
	public static final String BILLS_SUBSCRIPTION_STATUS = "/subscriptions/status";
	public static final String BILLS_SUBSCRIPTION_PAYMENTS = "/subscriptions/payments";
	public static final String BILLS_SUBSCRIPTION_LINK = "/subscriptions/link";
	public static final String BILLS_SUBSCRIPTION_SKIP = "/subscriptions/skip";
	public static final int BILL_LINK_LOOKBACK_DAYS = 90;
	public static final int BILL_ALERT_DAYS = 5;
	public static final int BILL_MONTHLY_LINK_BUFFER_DAYS = 5;
	public static final String BILL_KIND_CARD = "card";
	public static final String BILL_KIND_SUBSCRIPTION = "subscription";
	public static final String BILL_STATE_OPEN = "open";
	public static final String BILL_STATE_CHECK = "check";
	public static final List<String> BILL_FREQUENCIES = List.of("weekly", "monthly", "quarterly", "half_yearly", "yearly");
	public static final List<String> BILL_STATUSES = List.of("active", "paused", "cancelled");
	public static final int BILL_NAME_MAX_LENGTH = 60;
	public static final long BILL_AMOUNT_MAX = 100_000_000L;
	public static final int BILL_START_AHEAD_DAYS = 800;
	public static final int BILL_SUGGEST_MONTHS = 6;
	public static final int BILL_SUGGEST_RECENT_DAYS = 45;
	public static final int BILL_CARD_LOOKBACK_DAYS = 30;
	public static final String NET_WORTH_HISTORY = "/net-worth/history";

	// AI Life: the user's own figures worked out by rule, and a plan the AI agent words from them
	public static final String LIFE_BASE = "/wealth-service/api/v1/life";
	public static final String LIFE_VIEW = "/view";
	public static final String LIFE_PLAN = "/plan";
	public static final String LIFE_PLANNER_VIEW = "/planner/view";
	public static final String LIFE_PLANNER_CALC = "/planner/calc";
	public static final String LIFE_PLANNER_SAVE = "/planner/save";
	public static final String LIFE_PLANNER_DELETE = "/planner/delete";
	public static final String LIFE_STATUS_NONE = "none";
	public static final String LIFE_STATUS_MAKING = "making";
	public static final String LIFE_STATUS_READY = "ready";
	public static final String LIFE_STATUS_FAILED = "failed";
	public static final int LIFE_ROWS_MAX = 6000;
	public static final int LIFE_PLAN_EXPIRY_SECONDS = 180;
	public static final int LIFE_PLAN_STEPS_MAX = 6;
	public static final int LIFE_PLAN_TEXT_MAX_LENGTH = 400;
	public static final int LIFE_PLAN_SUMMARY_MAX_LENGTH = 700;
	public static final int LIFE_PLAN_TITLE_MAX_LENGTH = 120;
	public static final int LIFE_INSIGHTS_MAX = 6;

	public static final String JOBS_BASE = "/wealth-service/api/v1/jobs";
	public static final String JOBS_GET = "/get";
	public static final String JOBS_SAVE = "/save";
	public static final String JOBS_CLEAR = "/clear";
	public static final String JOBS_RESUME_PARSE = "/resume/parse";
	public static final String JOBS_WORK_ANY = "any";
	public static final java.util.List<String> JOBS_WORK_MODES = java.util.List.of("any", "remote", "hybrid", "onsite");
	public static final int JOBS_ROLE_MAX_LENGTH = 80;
	public static final int JOBS_OTHER_ROLES_MAX = 2;
	public static final int JOBS_SKILL_MAX_LENGTH = 40;
	public static final int JOBS_SKILLS_MAX = 30;
	public static final int JOBS_LOCATION_MAX_LENGTH = 60;
	public static final int JOBS_LOCATIONS_MAX = 5;
	public static final int JOBS_EXPERIENCE_MAX = 60;
	public static final int JOBS_SALARY_LAKH_MAX = 10000;
	public static final int JOBS_NOTICE_DAYS_MAX = 365;
	public static final int JOBS_RESUME_BASE64_MAX = 3_000_000;
	public static final int JOBS_RESUME_PAGES_MAX = 10;
	public static final String JOBS_HIDE = "/hide";
	public static final String INTERNAL_JOB_FEED_BASE = "/wealth-service/api/v1/internal/job-feed";
	public static final String INTERNAL_JOB_FEED_TARGETS = "/targets";
	public static final String INTERNAL_JOB_FEED_INGEST = "/ingest";
	public static final int JOB_FEED_TARGETS_MAX = 40;
	public static final int JOB_FEED_POSTINGS_MAX = 100;
	public static final int JOB_FEED_URL_MAX_LENGTH = 1000;
	public static final int JOB_FEED_TITLE_MAX_LENGTH = 200;
	public static final int JOB_FEED_TEXT_MAX_LENGTH = 150;
	public static final int JOB_FEED_DESCRIPTION_MAX_LENGTH = 600;
	public static final int JOB_FEED_CANDIDATES_MAX = 2000;
	public static final int JOB_LIST_MAX = 30;
	public static final int JOB_LIST_MIN_SCORE = 40;
	public static final String JOBS_ALERTS_FETCH = "/alerts/fetch";
	public static final String JOB_SOURCE_NAUKRI_ALERT = "naukri-alert";
	public static final String JOB_SOURCE_LINKEDIN_ALERT = "linkedin-alert";
	public static final String JOB_ALERT_MAIL_QUERY = "from:(naukri.com OR linkedin.com) newer_than:30d";
	public static final int JOB_ALERT_MAIL_MAX = 30;
	public static final int JOB_ALERT_JOBS_MAX = 200;
}
