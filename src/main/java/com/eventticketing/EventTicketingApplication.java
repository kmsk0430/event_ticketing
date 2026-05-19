package com.eventticketing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class EventTicketingApplication {

	public static void main(String[] args) {
		SpringApplication.run(EventTicketingApplication.class, args);
	}

}
