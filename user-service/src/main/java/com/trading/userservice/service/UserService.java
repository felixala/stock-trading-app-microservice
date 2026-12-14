package com.trading.userservice.service;

import com.trading.userservice.dto.AuthResponse;
import com.trading.userservice.dto.LoginRequest;
import com.trading.userservice.dto.RegisterRequest;
import com.trading.userservice.dto.UserResponse;
import com.trading.userservice.entity.User;
import com.trading.userservice.repository.UserRepository;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.math.BigDecimal;
import java.security.Key;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * @author felixlaura
 **/

@Service
@Slf4j
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    private static final String USER_REGISTERED_TOPIC = "user.registered";

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt,expiration}")
    private long jwtExpiration;

    @Value("${jwt.refresh-expiration}")
    private long refreshExpiration;

    /**
     * Register a new trader
     * @param request
     * @return
     */
    public AuthResponse register(RegisterRequest request) {
        log.info("Registering user {}", request.getEmail());

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new RuntimeException("Email already registered" + request.getEmail());
        }
        User user = new User();
        user.setFirstName(request.getFirstName());
        user.setLastName(request.getFirstName());
        user.setEmail(request.getEmail());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setWalletBalance(request.getInitialDeposit() != null
                ? request.getInitialDeposit()
                : BigDecimal.valueOf(100000));

        User savedUser = userRepository.save(user);
        log.info("User registered {}", savedUser.getId());

        // Publish user,registered event
        Map<String, Object> userRegisteredEvent = new HashMap<>();
        userRegisteredEvent.put("userId", savedUser.getId());
        userRegisteredEvent.put("email", savedUser.getEmail());
        userRegisteredEvent.put("firstName", savedUser.getFirstName());
        userRegisteredEvent.put("lastName", savedUser.getLastName());
        userRegisteredEvent.put("walletBalance", savedUser.getWalletBalance());

        kafkaTemplate.send(USER_REGISTERED_TOPIC, savedUser.getId(), userRegisteredEvent);

        String token = generateToken(savedUser.getId(), savedUser.getEmail());

        String refreshToken =  generateRefreshToken(savedUser.getId());

        return buildAuthResponse(savedUser, token, refreshToken);
    }

    /**
     * Login
     */
    public AuthResponse login(LoginRequest request) {
        log.info("Login attempt: {}", request.getEmail());

        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new RuntimeException("User not found: " + request.getEmail()));

        if(!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new RuntimeException("Invalid Credentials");
        }

        log.info("Login successfully: {}", user.getId());

        String token = generateToken(user.getId(), user.getEmail());

        String refreshToken =  generateRefreshToken(user.getId());

        return buildAuthResponse(user, token, refreshToken);
    }


    /**
     * Get User By Id
     * Called by other services via Feign (internal)
     * @param userId
     * @return
     */
    public UserResponse getUserById(String userId){
        User user =  userRepository.findById(userId).orElseThrow(() -> new RuntimeException("User not found: " + userId));

        return mapToResponse(user);
    }

    /**
     * Add funds to wallet
     * @param userId
     * @param amount
     * @return
     */
    public UserResponse addFunds(String userId, BigDecimal amount){
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("User not found: " + userId));

        user.setWalletBalance(user.getWalletBalance().add(amount));
        User savedUser =  userRepository.save(user);

        log.info("Funds added: {} to user: {}", amount, userId);

        return mapToResponse(user);
    }

    /**
     * Deduct funds fromwallet - Called on BUY Order
     * @param userId
     * @param amount
     * @return
     */
    public UserResponse deductFunds(String userId, BigDecimal amount){
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("User not found: " + userId));

        if(user.getWalletBalance().compareTo(amount) < 0){
            throw new RuntimeException("Insufficient Funds");
        }
        user.setWalletBalance(user.getWalletBalance().subtract(amount));

        User savedUser =  userRepository.save(user);

        log.info("Funds deducted: {} to user: {}", amount, userId);

        return mapToResponse(user);
    }

    /**
     * Credit funds to wallet -  Called SELL Order
     * @param userId
     * @param amount
     * @return
     */
    public UserResponse creditFunds(String userId, BigDecimal amount){
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("User not found: " + userId));

        user.setWalletBalance(user.getWalletBalance().add(amount));
        User savedUser =  userRepository.save(user);

        log.info("Funds credited: {} to user: {}", amount, userId);

        return mapToResponse(user);
    }

    private String generateToken(String userId, String email) {
        return Jwts.builder()
                .claim("userId", userId)
                .subject(email)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + jwtExpiration))
                .signWith(getSignInKey()) // Automatically uses HS256 based on your SecretKey size
                .compact();


//        return Jwts.builder()
//                .claim("userId", userId)
//                .setSubject(email)
//                .setIssuedAt(new Date())
//                .setExpiration(new Date(System.currentTimeMillis() + jwtExpiration))
//                .signWith(getSignInKey(), SignatureAlgorithm.HS256);
    }

    private String generateRefreshToken(String userId) {

        return Jwts.builder()
                .claim("userId", userId)
                .subject(userId)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + refreshExpiration))
                .signWith(getSignInKey()) // Automatically uses HS256 based on your SecretKey size
                .compact();


//        return Jwts.builder()
//                .claim("userId", userId)
//                .setSubject(userId)
//                .setIssuedAt(new Date())
//                .setExpiration(new Date(System.currentTimeMillis() + refreshExpiration))
//                .signWith(getSignInKey(), SignatureAlgorithm.HS256);
    }

    private SecretKey getSignInKey() {
        byte[] keyBytes = Decoders.BASE64.decode(secret);
        return Keys.hmacShaKeyFor(keyBytes);
    }

    private AuthResponse buildAuthResponse(User user, String token, String refreshToken) {
        AuthResponse response = new AuthResponse();
        response.setAccessToken(token);
        response.setUserId(user.getId());
        response.setEmail(user.getEmail());
        response.setFirstName(user.getFirstName());
        response.setLastName(user.getLastName());
        response.setRefreshToken(refreshToken);
        response.setWalletBalance(user.getWalletBalance());

        return response;
    }

    private UserResponse mapToResponse(User user) {
        UserResponse userResponse = new UserResponse();
        userResponse.setId(user.getId());
        userResponse.setFirstName(user.getFirstName());
        userResponse.setLastName(user.getLastName());
        userResponse.setEmail(user.getEmail());
        userResponse.setWalletBalance(user.getWalletBalance());
        userResponse.setStatus(user.getStatus());
        userResponse.setCreatedAt(user.getCreatedAt());
        return userResponse;

    }

}