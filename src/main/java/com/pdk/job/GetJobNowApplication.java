package com.pdk.job;

import com.pdk.job.auth.service.AdminProvisioning;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GetJobNowApplication {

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
