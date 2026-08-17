package top.saymzx.easycontrol.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import top.saymzx.easycontrol.app.databinding.ActivityLogViewBinding;
import top.saymzx.easycontrol.app.helper.LogManager;

public class LogViewActivity extends Activity {
    private ActivityLogViewBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLogViewBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        refreshLog();

        binding.btnCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("log", binding.logText.getText().toString()));
            Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show();
        });

        binding.btnClear.setOnClickListener(v -> {
            LogManager.clear();
            refreshLog();
            Toast.makeText(this, "日志已清除", Toast.LENGTH_SHORT).show();
        });

        binding.btnClose.setOnClickListener(v -> finish());
    }

    private void refreshLog() {
        String log = LogManager.readAll();
        binding.logText.setText(log);
        binding.logText.setMovementMethod(new ScrollingMovementMethod());
        binding.logText.post(() -> {
            if (binding.logText.getLayout() != null) {
                int scrollAmount = binding.logText.getLayout().getLineTop(binding.logText.getLineCount()) - binding.logText.getHeight();
                binding.logText.scrollTo(0, Math.max(0, scrollAmount));
            }
        });
    }
}