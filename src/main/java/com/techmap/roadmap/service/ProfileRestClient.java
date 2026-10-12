package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.excelimport.ProfileApiResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileRestClient {

    private final RestTemplate profileRestTemplate;

    public Optional<ProfileApiResponse.UserData> findUserByEmail(String email) {
        try {
            String url = "/users?email={email}&size=1";
            ProfileApiResponse response = profileRestTemplate.getForObject(url, ProfileApiResponse.class, email);
            if (response != null && response.getResult() != null
                    && response.getResult().getData() != null
                    && !response.getResult().getData().isEmpty()) {
                return Optional.of(response.getResult().getData().get(0));
            }
            return Optional.empty();
        } catch (Exception ex) {
            log.warn("Failed to find user by email {}: {}", email, ex.getMessage());
            return Optional.empty();
        }
    }
}
