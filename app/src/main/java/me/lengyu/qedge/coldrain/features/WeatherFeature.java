package me.lengyu.qedge.coldrain.features;

import org.json.JSONObject;

import me.lengyu.qedge.coldrain.ColdRainCore;
import me.lengyu.qedge.coldrain.ColdRainFeature;
import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.utils.HttpUtils;
/**
 * @Author 冷雨
 * @Description 天气系统处理
 */
public class WeatherFeature implements ColdRainFeature {

    @Override
    public boolean shouldHandle(MsgData msgData) {
        String text = msgData.msg.trim();
        if (text.equals("天气系统")) return true;
        if (text.startsWith("详细天气#") || text.matches("详细天气#.*#.*")) return true;
        if (text.startsWith("卡片天气")) return true;
        return false;
    }

    @Override
    public void handle(MsgData msgData, ColdRainCore core) {
        final String text = msgData.msg.trim();
        final String peerUin = msgData.peerUin;

        if (text.equals("天气系统")) {
            String menu = "天气系统:\n详细天气#省#市\n卡片天气+地区(具体)";
            core.reply(msgData, menu);
            return;
        }

        final ColdRainCore finalCore = core;
        ModuleScope.launchIOJava("WeatherFeature", () -> {
                try {
                    handleWeather(msgData, text, peerUin, finalCore);
                } catch (Throwable e) {
                    finalCore.reply(msgData, "出错: " + e.getMessage());
                }
        });
    }

    private void handleWeather(MsgData msgData, String text, String peerUin, ColdRainCore core) throws Exception {
        if (text.matches("详细天气#[\\s\\S]+#[\\s\\S]+")) {
            String[] parts = text.split("#");
            if (parts.length < 3) {
                core.reply(msgData, "格式错误，应为：详细天气#省份#城市");
                return;
            }
            String one = parts[1];
            String two = parts[2];
            String url = HttpUtils.get("https://wis.qq.com/weather/common?refer=mimprogram&source=wxa&weather_type=observe%7Calarm%7Cair%7Cforecast_1h%7Cforecast_24h%7Cindex%7Climit%7Ctips%7Crise&province=" + urlEncode(one) + "&city=" + urlEncode(two) + "&county=");
            if (url == null || url.isEmpty()) {
                core.reply(msgData, "获取天气失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            int status = json.optInt("status", -1);
            if (status == 200) {
                JSONObject dataJson = json.getJSONObject("data");
                String air = dataJson.optString("air");
                String observe = dataJson.optString("observe");
                String index = dataJson.optString("index");
                if (air.equals("{}") || observe.equals("{}") || index.equals("{}")) {
                    core.reply(msgData, "获取空气质量或天气失败");
                    return;
                }
                JSONObject jsonAir = new JSONObject(air);
                int aqi = jsonAir.getInt("aqi");
                int aqiLevel = jsonAir.getInt("aqi_level");
                String aqiName = jsonAir.getString("aqi_name");

                JSONObject jsonObserve = new JSONObject(observe);
                String degree = jsonObserve.getString("degree");
                String humidity = jsonObserve.getString("humidity");
                String precipitation = jsonObserve.getString("precipitation");
                String pressure = jsonObserve.getString("pressure");
                String weather = jsonObserve.getString("weather");
                String windPower = jsonObserve.optString("wind_power");
                String windDirectionName = jsonObserve.optString("wind_direction_name");

                JSONObject jsonIndex = new JSONObject(index);

                StringBuilder sb = new StringBuilder();
                sb.append("城市:").append(one).append(" ").append(two).append("\n");
                sb.append("天气:").append(weather).append("(降水量:").append(precipitation).append(")\n");
                sb.append("空气质量:").append(aqi).append("(").append(aqiLevel).append("级,").append(aqiName).append(")\n");
                sb.append("大气温度:").append(degree).append("℃\n");
                sb.append("大气湿度:").append(humidity).append("%\n");
                sb.append("大气气压:").append(pressure).append("\n");
                sb.append("风向:").append(windDirectionName).append("(风力:").append(windPower).append("级)\n\n");

                String[] indexes = {"airconditioner", "allergy", "carwash", "chill", "clothes", "cold", "comfort", "diffusion", "dry", "drying", "fish", "heatstroke", "mood", "makeup", "morning", "sunglasses", "sunscreen", "tourism", "traffic", "ultraviolet", "umbrella"};
                for (String idx : indexes) {
                    if (jsonIndex.has(idx)) {
                        sb.append(jsonIndex.getJSONObject(idx).getString("detail")).append("\n");
                    }
                }
                core.reply(msgData, sb.toString());
            } else {
                core.reply(msgData, "查询详细天气失败");
            }
            return;
        }
    }

    private static String urlEncode(String str) {
        try {
            return java.net.URLEncoder.encode(str, "UTF-8");
        } catch (Exception e) {
            return str;
        }
    }
}
