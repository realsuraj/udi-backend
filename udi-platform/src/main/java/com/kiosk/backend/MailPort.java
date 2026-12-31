package com.kiosk.backend;

import jakarta.mail.MessagingException;

interface MailPort {
  NotificationMail.Sender sender();
  String serverEmail();
  boolean configured(NotificationMail.Sender sender);
  boolean configured();
  void verifyGoogle(String email, String password) throws MessagingException;
  void send(String recipients, String subject, String body);
}
