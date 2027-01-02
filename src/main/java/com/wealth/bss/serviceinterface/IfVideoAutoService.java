package com.wealth.bss.serviceinterface;

// A planned AI video with "make by itself" on is taken from story to YouTube without the owner pressing each step.
public interface IfVideoAutoService {

	// Called every minute by the video tick; the steps run on a thread of their own.
	void tick();
}
