package com.wealth.bss.serviceinterface;

import java.util.List;

import com.wealth.common.model.dto.videoideas.ChannelReportDto;

// The YouTube report and the blog report on Video ideas. The YouTube totals are counted here, and the channel's search phrases and origins are read here
// when its kept sign-in has the numbers right; the blog's numbers are sent by the owner's laptop.
public interface IfChannelReportService {

	// The channel's reports: YouTube first, then the blog; a source never counted is left out. The caller has checked the role and that the channel is the user's.
	List<ChannelReportDto> reports(String channelId);

	// Counts the public videos of every active channel every few hours, behind the request. A failure is logged and never reaches the caller.
	void countDue();

	// Once a day in the evening, reads the search phrases and origins of every channel whose kept sign-in has the numbers right, behind the request.
	// A failure is logged and never reaches the caller.
	void listsDue();
}
