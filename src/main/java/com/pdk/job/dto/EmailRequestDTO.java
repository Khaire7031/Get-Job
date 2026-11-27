
package com.pdk.job.dto;

import java.util.UUID;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;

@Data
@Getter 
@Setter
public class EmailRequestDTO {

    private UUID jobId;

    private String candidateName;
    private String candidateEmail;
    private String phone;

    private String linkedin;
    private String github;
    private String leetcode;
    private String hackerrank;
    private String geeksforgeeks;

    private String resumeLink;
}
