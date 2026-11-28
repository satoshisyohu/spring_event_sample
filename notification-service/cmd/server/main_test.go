package main

import "testing"

func TestLoadConfig(t *testing.T) {
	tests := []struct {
		name    string
		env     map[string]string
		want    config
		wantErr bool
	}{
		{name: "未設定", want: config{port: "8081"}},
		{name: "PORT", env: map[string]string{"PORT": "8080"}, want: config{port: "8080"}},
		{
			name: "リフレクションを有効にする",
			env:  map[string]string{"ENABLE_REFLECTION": "true"},
			want: config{port: "8081", reflection: true},
		},
		{name: "リフレクションを無効にする", env: map[string]string{"ENABLE_REFLECTION": "false"}, want: config{port: "8081"}},
		{name: "真偽値でない", env: map[string]string{"ENABLE_REFLECTION": "yes"}, wantErr: true},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			got, err := loadConfig(func(key string) string { return tt.env[key] })

			if (err != nil) != tt.wantErr {
				t.Fatalf("err = %v, wantErr %v", err, tt.wantErr)
			}
			if got != tt.want {
				t.Errorf("config = %+v, want %+v", got, tt.want)
			}
		})
	}
}
