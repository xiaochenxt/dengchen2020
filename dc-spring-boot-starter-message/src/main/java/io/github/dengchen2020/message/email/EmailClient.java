package io.github.dengchen2020.message.email;

import jakarta.activation.DataSource;
import jakarta.activation.FileDataSource;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.util.StringUtils;

import java.util.Date;
import java.util.concurrent.CompletableFuture;

import static io.github.dengchen2020.core.utils.EmptyConstant.EMPTY_STRING_ARRAY;

/**
 * 邮件发送客户端
 *
 * @author xiaochen
 * @since 2024/6/4
 */
@NullMarked
public class EmailClient {

    private static final Logger log = LoggerFactory.getLogger(EmailClient.class);

    private final AsyncTaskExecutor executor;

    static final AsyncTaskExecutor defaultExecutor = new VirtualThreadTaskExecutor("email-");

    private final JavaMailSender javaMailSender;

    private final String username;
    private final String[] to;

    public EmailClient(JavaMailSender javaMailSender) {
        this(javaMailSender, EMPTY_STRING_ARRAY, defaultExecutor);
    }

    public EmailClient(JavaMailSender javaMailSender, String @Nullable... to) {
        this(javaMailSender, to, defaultExecutor);
    }

    public EmailClient(JavaMailSender javaMailSender, String @Nullable[] to, AsyncTaskExecutor executor) {
        this(javaMailSender, null, to, executor);
    }

    public EmailClient(JavaMailSender javaMailSender,@Nullable String username, String @Nullable[] to, AsyncTaskExecutor executor) {
        if (StringUtils.hasText(username)) {
            this.username = username;
        } else {
            if (javaMailSender instanceof JavaMailSenderImpl javaMailSenderImpl) {
                if (!StringUtils.hasText(javaMailSenderImpl.getUsername())) throw new IllegalArgumentException("邮箱邮箱发件人用户名不能为空");
                this.username = javaMailSenderImpl.getUsername();
            }else {
                throw new IllegalArgumentException("邮箱发件人用户名不能为空");
            }
        }
        this.javaMailSender = javaMailSender;
        this.to = to == null ? EMPTY_STRING_ARRAY : to;
        this.executor = executor;
    }

    /**
     * 发送简单文本邮件
     * @param subject 主题
     * @param text 文本内容
     */
    public CompletableFuture<Boolean> sendText(String subject, String text) {
        return sendText(subject, text, to);
    }

    /**
     * 发送简单文本邮件
     *
     * @param subject 主题
     * @param text    文本内容
     * @param to      收件人邮箱
     * @return
     */
    public CompletableFuture<Boolean> sendText(String subject, String text, String... to) {
        if (to.length == 0) {
            log.error("未指定收件人邮箱，邮件无法发送");
            return CompletableFuture.completedFuture(false);
        }
        return executor.submitCompletable(() -> {
            try {
                var mail = new SimpleMailMessage();
                mail.setFrom(username);
                mail.setTo(to);
                mail.setSentDate(new Date());
                mail.setSubject(subject);
                mail.setText(text);
                javaMailSender.send(mail);
                return true;
            } catch (Exception e) {
                log.error("邮件发送失败，subject：{}，text：{}，to：{}，异常信息：", subject, text, to, e);
                return false;
            }
        });
    }

    /**
     * 发送mime邮件
     * @param subject 主题
     * @param html html内容
     */
    public CompletableFuture<Boolean> sendMime(String subject, String html) {
        return sendMime(subject, html, null, null, to);
    }

    /**
     * 发送mime邮件
     * @param subject 主题
     * @param html html内容
     * @param to 收件人邮箱
     */
    public CompletableFuture<Boolean> sendMime(String subject, String html, String... to) {
        return sendMime(subject, html, null, null, to);
    }

    /**
     * 发送mime邮件
     * @param subject 主题
     * @param html html内容
     * @param attachments 附件
     */
    public CompletableFuture<Boolean> sendMime(String subject, String html, DataSource @Nullable... attachments) {
        return sendMime(subject, html, attachments, null, to);
    }

    /**
     * 发送mime邮件
     * @param subject 主题
     * @param html html内容
     * @param attachments 附件
     * @param to 收件人邮箱
     */
    public CompletableFuture<Boolean> sendMime(String subject, String html, DataSource @Nullable[] attachments, String... to) {
        return sendMime(subject, html, attachments, null, to);
    }

    /**
     * 发送mime邮件
     * @param subject 主题
     * @param html html内容
     * @param attachments 附件
     * @param inlines 内联元素文件，一般不用这个也不推荐使用，html中使用src等方式引入即可
     */
    public CompletableFuture<Boolean> sendMime(String subject, String html, DataSource @Nullable[] attachments, DataSource @Nullable... inlines) {
        return sendMime(subject, html, attachments, inlines, to);
    }

    /**
     * 发送mime邮件
     * @param subject 主题
     * @param html html内容
     * @param attachments 附件
     * @param inlines 内联元素文件，一般不用这个也不推荐使用，html中使用src等方式引入即可
     * @param to 收件人邮箱
     */
    public CompletableFuture<Boolean> sendMime(String subject, String html, DataSource @Nullable[] attachments, DataSource @Nullable[] inlines, String... to) {
        if (to.length == 0) {
            log.error("未指定收件人邮箱，mime邮件无法发送");
            return CompletableFuture.completedFuture(false);
        }
        return executor.submitCompletable(() -> {
            try {
                var mime = new MimeMessageHelper(javaMailSender.createMimeMessage(), true, "UTF-8");
                mime.setFrom(username);
                mime.setTo(to);
                mime.setSubject(subject);
                mime.setText(html, true);
                if (attachments != null) {
                    for (var attachment : attachments) {
                        if (attachment instanceof FileDataSource fileDataSource) fileDataSource.setFileTypeMap(mime.getFileTypeMap());
                        mime.addAttachment(attachment.getName(), attachment);
                    }
                }
                if (inlines != null) {
                    for (var inline : inlines) {
                        if (inline instanceof FileDataSource fileDataSource) fileDataSource.setFileTypeMap(mime.getFileTypeMap());
                        mime.addInline(inline.getName(), inline);
                    }
                }
                javaMailSender.send(mime.getMimeMessage());
                return true;
            } catch (Exception e) {
                log.error("mime邮件发送失败，subject：{}，html：{}，inlines：{}，attachments：{}，to：{}，异常信息：", subject, html, inlines, attachments, to, e);
                return false;
            }
        });
    }

}
