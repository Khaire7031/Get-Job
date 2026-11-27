
package com.pdk.job.service.EmailService;

import com.pdk.job.dto.EmailRequestDTO;

public class EmailTemplate {

        public static String generateSubject(
                        EmailRequestDTO request,
                        String jobTitle) {

                return "Application for " + jobTitle
                                + " - " + request.getCandidateName();
        }

        public static String generateBody(
                        EmailRequestDTO request,
                        String jobTitle,
                        String companyName) {

                StringBuilder email = new StringBuilder();

                email.append("<html><body>");

                email.append("<p>Dear Hiring Team,</p>");

                email.append("<p>");
                email.append("I am writing to apply for the <b>")
                                .append(escapeHtml(jobTitle))
                                .append("</b> position at <b>")
                                .append(escapeHtml(companyName))
                                .append("</b>.");
                email.append("</p>");

                email.append("<p>");
                email.append("Please find my profile and resume links below ")
                                .append("for your consideration.");
                email.append("</p>");

                email.append("<p>");
                email.append("<b>Name:</b> ")
                                .append(escapeHtml(request.getCandidateName()))
                                .append("<br>");

                email.append("<b>Email:</b> ")
                                .append(escapeHtml(request.getCandidateEmail()))
                                .append("<br>");

                email.append("<b>Phone:</b> ")
                                .append(escapeHtml(request.getPhone()));
                email.append("</p>");

                email.append("<p><b>Professional Profiles:</b><br>");

                appendLink(email, "LinkedIn", request.getLinkedin());
                appendLink(email, "GitHub", request.getGithub());
                appendLink(email, "LeetCode", request.getLeetcode());
                appendLink(email, "HackerRank", request.getHackerrank());
                appendLink(email, "GeeksforGeeks", request.getGeeksforgeeks());
                appendLink(email, "Resume / CV", request.getResumeLink());

                email.append("</p>");

                email.append("<p>");
                email.append("Thank you for your time and consideration. ")
                                .append("I look forward to hearing from you.");
                email.append("</p>");

                // Default candidate signature
                email.append("<p>");
                email.append("Best regards,<br>");
                email.append("<b>")
                                .append(escapeHtml(request.getCandidateName()))
                                .append("</b><br>");

                email.append(escapeHtml(request.getPhone()))
                                .append("<br>");

                email.append(escapeHtml(request.getCandidateEmail()));
                email.append("</p>");

                email.append("</body></html>");

                email.append("<table style='margin-top:20px; font-family:Arial,sans-serif;'>");

                email.append("<tr><td>Best regards,</td></tr>");

                email.append("<tr><td style='font-weight:bold; color:#222222;'>")
                                .append(escapeHtml(request.getCandidateName()))
                                .append("</td></tr>");

                email.append("<tr><td style='color:#2563eb; font-weight:bold;'>")
                                .append("Get Job Now")
                                .append("</td></tr>");

                email.append("<tr><td style='padding-top:10px;'>")
                                .append("<img src='https://t4.ftcdn.net/jpg/01/32/53/51/360_F_132535148_X7mM3k8egQ5QrR5dMLyi9zrvBC2dYCyw.jpg' ")
                                .append("alt='Get Job Now' width='250' ")
                                .append("style='display:block; max-width:100%; height:auto;'>")
                                .append("</td></tr>");

                email.append("</table>");

                return email.toString();
        }

        private static void appendLink(
                        StringBuilder email,
                        String label,
                        String url) {

                if (url == null || url.isBlank()) {
                        return;
                }

                String trimmedUrl = url.trim();

                // Only allow HTTP and HTTPS links
                if (!trimmedUrl.startsWith("https://")
                                && !trimmedUrl.startsWith("http://")) {
                        return;
                }

                email.append("<a href=\"")
                                .append(escapeHtml(trimmedUrl))
                                .append("\">")
                                .append(escapeHtml(label))
                                .append("</a><br>");
        }

        private static String escapeHtml(String value) {

                if (value == null) {
                        return "";
                }

                return value
                                .replace("&", "&amp;")
                                .replace("<", "&lt;")
                                .replace(">", "&gt;")
                                .replace("\"", "&quot;")
                                .replace("'", "&#39;");
        }
}
