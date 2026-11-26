package co.vidacruz.asistente;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AsistenteApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsistenteApplication.class, args);
    }
}
