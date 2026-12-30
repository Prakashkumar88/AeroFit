import axios from "axios";
import { store } from "../store/store";
import { expireSession } from "../store/authSlice";

const defaultApiUrl = import.meta.env?.PROD ? "/api" : "http://localhost:8080/api";
const API_URL = import.meta.env?.VITE_API_BASE_URL || defaultApiUrl;

const api = axios.create({
  baseURL: API_URL,
  timeout: 15000,
});

api.interceptors.request.use((config) => {
  const token = store.getState().auth.token;
  if (token) {
    config.headers["Authorization"] = `Bearer ${token}`;
  }
  return config;
});

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error?.response?.status;
    if (status === 401 && store.getState().auth.token) {
      store.dispatch(expireSession());
    }
    return Promise.reject(error);
  }
);

export const extractApiErrorMessage = (error, fallbackMessage = "Something went wrong. Please try again.") => {
  if (!error?.response) {
    if (error?.code === "ECONNABORTED") {
      return "Request timed out while contacting AeroFit services. Please try again.";
    }
    return "Unable to reach AeroFit services. Please verify your connection and try again.";
  }

  const { status, data } = error.response;
  if (status === 401) {
    return "Your session has expired or is invalid. Please sign in again.";
  }
  if (status === 403) {
    return data?.message || "You are not authorized to access or modify this resource.";
  }
  if (status === 404) {
    return data?.message || "The requested record could not be found.";
  }
  if (status === 503) {
    return data?.message || "Backend service is temporarily unavailable. Please try again shortly.";
  }

  if (data?.fieldErrors && typeof data.fieldErrors === "object") {
    const messages = Object.values(data.fieldErrors).filter(Boolean);
    if (messages.length > 0) {
      return messages.join(" • ");
    }
  }

  return data?.message || fallbackMessage;
};

export const getActivities = () => api.get("/activities");
export const addActivity = (activity) => api.post("/activities", activity);
export const getActivity = (id) => api.get(`/activities/${encodeURIComponent(id)}`);
export const retryActivityAi = (id) => api.post(`/activities/${encodeURIComponent(id)}/retry-ai`);
export const getActivityDetail = (id) => api.get(`/recommendations/activity/${encodeURIComponent(id)}`);
export const getUserRecommendations = (userId) => api.get(`/recommendations/user/${encodeURIComponent(userId)}`);
export const getCurrentUserProfile = () => api.get("/users/me");

export default api;
