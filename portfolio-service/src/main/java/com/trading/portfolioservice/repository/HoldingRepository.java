package com.trading.portfolioservice.repository;

import com.trading.portfolioservice.entity.Holding;
import org.springframework.data.jpa.repository.JpaRepository;

import javax.swing.text.html.Option;
import java.util.List;
import java.util.Optional;

/**
 * @author felixlaura
 **/
public interface HoldingRepository extends JpaRepository<Holding, String> {

    List<Holding> findByUserId(String userId);

    Optional<Holding> findByUserIdAndSymbol(String userId, String symbol);
}
