package com.pdk.job;

import java.time.Clock;

import com.pdk.job.auth.service.AdminProvisioning;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class GetJobNowApplication {

    @Bean(defaultCandidate = false)
    Clock jobClock() {
        return Clock.systemUTC();
    }

	public static void main(String[] args) {
		if (args.length > 0 && "promote-admin".equals(args[0])) {
			System.exit(AdminProvisioning.run(args, System.getenv()));
			return;
		}
		SpringApplication.run(GetJobNowApplication.class, args);
		System.out.println("--------------------------------------------------");
		System.out.println("GetJobNowApplication started successfully");
		System.out.println("--------------------------------------------------");
		
	}

}
