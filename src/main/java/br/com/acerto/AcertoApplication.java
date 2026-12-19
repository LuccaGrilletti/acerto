package br.com.acerto;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AcertoApplication {

	public static void main(String[] args) {
		SpringApplication.run(AcertoApplication.class, args);
	}

}
