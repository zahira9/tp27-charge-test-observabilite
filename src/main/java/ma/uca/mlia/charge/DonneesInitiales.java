package ma.uca.mlia.charge;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DonneesInitiales {

    @Bean
    ApplicationRunner initialiser(CompteRepository repository) {
        return args -> {
            if (repository.count() == 0) {
                repository.save(new Compte(1L, "Amina", 100000));
                repository.save(new Compte(2L, "Youssef", 100000));
            }
        };
    }
}