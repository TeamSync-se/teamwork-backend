package com.teamwork.backend.resource;

interface ResourceStorage {

	void put(String key, ResourceUpload upload);

	void delete(String key);

}
