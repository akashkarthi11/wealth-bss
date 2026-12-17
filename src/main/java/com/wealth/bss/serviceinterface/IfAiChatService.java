package com.wealth.bss.serviceinterface;

import com.wealth.common.generic.KarthiException;

public interface IfAiChatService {

	String ask(String prompt) throws KarthiException;
}
