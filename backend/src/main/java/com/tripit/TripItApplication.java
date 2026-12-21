package com.tripit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class TripItApplication {

	public static void main(String[] args) {
		SpringApplication.run(TripItApplication.class, args);
	}

}
