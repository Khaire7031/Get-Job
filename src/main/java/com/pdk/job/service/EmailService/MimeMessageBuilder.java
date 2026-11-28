package com.pdk.job.service.EmailService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Base64;
import java.util.Properties;
import jakarta.activation.DataHandler;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import jakarta.mail.util.ByteArrayDataSource;
import com.google.api.services.gmail.model.Message;

final class MimeMessageBuilder {
    private static final String UTF8 = StandardCharsets.UTF_8.name();

    Message build(InternetAddress sender, InternetAddress recruiter, InternetAddress candidate,
            InternetAddress platform, String name, String subject, EmailTemplate.Rendered rendered, byte[] resume)
            throws MessagingException, IOException {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setFrom(new InternetAddress(sender.getAddress(), name, UTF8));
        message.setRecipient(jakarta.mail.Message.RecipientType.TO, recruiter);
        if (!same(recruiter, candidate)) {
            message.setRecipient(jakarta.mail.Message.RecipientType.CC, candidate);
        }
        message.setReplyTo(same(candidate, platform)
                ? new Address[]{candidate} : new Address[]{candidate, platform});
        message.setSubject(subject, UTF8);

        MimeMultipart related = new MimeMultipart("related");
        MimeBodyPart html = new MimeBodyPart();
        html.setText(rendered.html(), UTF8, "html");
        related.addBodyPart(html);
        for (var asset : rendered.assets()) {
            MimeBodyPart inline = binary(asset.bytes(), asset.type(), Part.INLINE);
            inline.setContentID("<" + asset.id() + ">");
            related.addBodyPart(inline);
        }

        MimeMultipart alternative = new MimeMultipart("alternative");
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText(rendered.plain(), UTF8);
        alternative.addBodyPart(plain);
        MimeBodyPart relatedPart = container(related);
        ContentType relatedType = new ContentType(related.getContentType());
        relatedType.setParameter("type", "text/html");
        relatedPart.setHeader("Content-Type", relatedType.toString());
        alternative.addBodyPart(relatedPart);

        MimeMultipart mixed = new MimeMultipart("mixed");
        mixed.addBodyPart(container(alternative));
        MimeBodyPart attachment = binary(resume, "application/pdf", Part.ATTACHMENT);
        attachment.setFileName(filename(name));
        mixed.addBodyPart(attachment);
        message.setContent(mixed);
        message.saveChanges();

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        message.writeTo(buffer);
        return new Message().setRaw(Base64.getUrlEncoder().withoutPadding().encodeToString(buffer.toByteArray()));
    }

    private static MimeBodyPart container(MimeMultipart multipart) throws MessagingException {
        MimeBodyPart part = new MimeBodyPart();
        part.setContent(multipart);
        return part;
    }

    private static MimeBodyPart binary(byte[] bytes, String type, String disposition) throws MessagingException {
        MimeBodyPart part = new MimeBodyPart();
        part.setDataHandler(new DataHandler(new ByteArrayDataSource(bytes, type)));
        part.setDisposition(disposition);
        return part;
    }

    private static boolean same(InternetAddress first, InternetAddress second) {
        return first.getAddress().equalsIgnoreCase(second.getAddress());
    }

    static String filename(String name) {
        String stem = Normalizer.normalize(name, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "").replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (stem.length() > 80) {
            stem = stem.substring(0, 80).replaceAll("_+$", "");
        }
        return (stem.isEmpty() ? "Candidate" : stem) + "_Resume.pdf";
    }
}
